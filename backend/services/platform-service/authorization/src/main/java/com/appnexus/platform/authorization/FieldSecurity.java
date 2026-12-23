package com.appnexus.platform.authorization;

import java.util.List;

/** 字段安全目录与最小披露规则；只登记已有后端执行点的字段，不接受任意属性路径。 */
public final class FieldSecurity {
    /** 强制字段限制；HIDDEN > MASKED > READ_ONLY，均不允许修改受限字段，普通角色不能解除限制。 */
    public enum Mode { READ_ONLY, MASKED, HIDDEN }
    /** 多角色限制取更严格模式：隐藏 > 脱敏 > 只读；任一种限制均禁止写入。 */
    public static Mode stricter(Mode left,Mode right){return left.ordinal()>=right.ordinal()?left:right;}
    /** 脱敏算法按语义类型统一复用，业务字段不编写专用算法。AMOUNT 用于金额/单价/数量等数值敏感列。 */
    public enum Kind { EMAIL, PHONE, PERSON_NAME, IDENTIFIER, BANK_ACCOUNT, TEXT, AMOUNT }
    /** @param resource 稳定资源名 @param field 稳定字段名 @param mode 强制限制模式；只读保留原文，脱敏/隐藏限制展示，均不额外授予功能或查询权 */
    public record Policy(String resource,String field,Mode mode) {}
    /** @param resource 稳定资源名 @param field 字段名 @param nameZh 中文名称 @param nameEn 英文名称 @param kind 敏感类型及算法 @param modes 已接通的展示限制 */
    public record Descriptor(String resource,String field,String nameZh,String nameEn,Kind kind,List<Mode> modes) {}
    private FieldSecurity() {}
    /**
     * 对受保护字段应用展示限制；隐藏返回 NULL，空值保持 NULL，短值整段遮盖避免暴露全部内容。
     * @param kind 目录登记的敏感类型，不能按字段名称猜测算法
     * @param value 数据库原值文本，仅在服务端处理，不进入日志
     * @param mode 强制展示模式，NULL 表示无额外限制
     * @return 原文、遮盖值或 NULL，不能用于写回数据库
     */
    public static String display(Kind kind,String value,Mode mode) {
        if(value==null||mode==Mode.HIDDEN)return null;
        if(mode==null||mode==Mode.READ_ONLY)return value;
        return switch(kind) {
            case EMAIL -> {int at=value.indexOf('@');yield at>0?value.substring(0,1)+"***@"+value.substring(at+1):"***";}
            case PHONE -> value.length()>7?value.substring(0,3)+"****"+value.substring(value.length()-4):"***";
            case PERSON_NAME -> value.isEmpty()?"***":value.substring(0,value.offsetByCodePoints(0,1))+"***";
            case IDENTIFIER,BANK_ACCOUNT -> value.length()>4?"****"+value.substring(value.length()-4):"***";
            case TEXT,AMOUNT -> "***";
        };
    }

    /**
     * 返回各敏感类型的标准脱敏预览样例，供授权中心展示效果说明，不包含真实业务数据。
     * @param kind 敏感类型
     * @return 脱敏展示样例
     */
    public static String sampleMasked(Kind kind) {
        if (kind == null) return "***";
        return switch (kind) {
            case EMAIL -> "a***@example.com";
            case PHONE -> "138****8000";
            case PERSON_NAME -> "张***";
            case IDENTIFIER -> "****5678";
            case BANK_ACCOUNT -> "****1234";
            case TEXT, AMOUNT -> "***";
        };
    }

    /**
     * 判断写入值是否疑似将脱敏占位符回写到服务端，防止前端误传星号覆盖数据库原文。
     * @param kind 字段敏感类型，可为空
     * @param submitted 客户端提交值
     * @param original 服务端当前原值，新增场景可为空
     * @return true 表示命中脱敏占位符或与原值脱敏结果一致
     */
    public static boolean looksMaskedPlaceholder(Kind kind, Object submitted, Object original) {
        if (!(submitted instanceof String text)) return false;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return false;
        if ("***".equals(trimmed) || "****".equals(trimmed)) return true;
        if (kind != null && original instanceof String raw && !raw.isEmpty()) {
            String masked = display(kind, raw, Mode.MASKED);
            return masked != null && masked.equals(trimmed) && !raw.equals(trimmed);
        }
        return false;
    }
}
