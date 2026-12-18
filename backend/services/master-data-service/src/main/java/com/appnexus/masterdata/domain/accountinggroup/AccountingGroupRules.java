package com.appnexus.masterdata.domain.accountinggroup;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** 核算组纯领域校验规则，独立于存储与 HTTP 传输。 */
public final class AccountingGroupRules {
    /** 允许最大树层级深度（根为 1，最大 6）。 */
    public static final int MAX_DEPTH = 6;
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

    private AccountingGroupRules() {}

    /** 违反领域规则时抛出，携带稳定的业务错误码和字段指示。 */
    public static final class Violation extends RuntimeException {
        private final int status;
        private final String code;

        /**
         * @param status HTTP 状态码（400/409）
         * @param code 稳定业务错误码
         * @param message 中文错误描述
         */
        public Violation(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = Objects.requireNonNull(code);
        }

        public int status() {
            return status;
        }

        public String code() {
            return code;
        }
    }

    /** 规范化并校验核算组编码，仅允许 1–64 个 ASCII 字母、数字、点、下划线或短横线。 */
    public static String requireCode(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new Violation(400, "ACCOUNTING_GROUP_INVALID", "核算组编码必填");
        }
        String code = raw.trim();
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new Violation(400, "ACCOUNTING_GROUP_INVALID",
                    "核算组编码仅允许 1-64 位字母、数字、点、下划线或短横线");
        }
        return code;
    }

    /** 规范化并校验核算组名称（去首尾空白后 1–200 字符）。 */
    public static String requireName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new Violation(400, "ACCOUNTING_GROUP_INVALID", "核算组名称必填");
        }
        String name = raw.trim();
        if (name.length() > 200) {
            throw new Violation(400, "ACCOUNTING_GROUP_INVALID", "核算组名称不能超过 200 个字符");
        }
        return name;
    }

    /** 规范化备注（空转空串，最多 500 字符）。 */
    public static String normalizeRemarks(String raw) {
        if (raw == null) {
            return "";
        }
        String remarks = raw.trim();
        if (remarks.length() > 500) {
            throw new Violation(400, "ACCOUNTING_GROUP_INVALID", "核算组备注不能超过 500 个字符");
        }
        return remarks;
    }

    /** 解析并校验可选 UUID 字段，非空无效格式一律拒绝。 */
    public static UUID parseOptionalUuid(String raw, String label) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException invalid) {
            throw new Violation(400, "ACCOUNTING_GROUP_INVALID", label + "格式无效");
        }
    }

    /** 解析并校验必填 UUID 字段。 */
    public static UUID parseRequiredUuid(String raw, String label) {
        UUID value = parseOptionalUuid(raw, label);
        if (value == null) {
            throw new Violation(400, "ACCOUNTING_GROUP_INVALID", label + "必填");
        }
        return value;
    }

    /**
     * 校验移动父节点不会形成环，并返回移动后本节点的深度。
     *
     * @param nodeId 当前节点 ID
     * @param targetParentId 目标父节点 ID（空表示根）
     * @param parentLinks 同租户全部节点 parentId 映射（nodeId -> parentId）
     * @param maxSubtreeOffset 当前节点自身为 0，其最深后代相对当前节点的深度差
     * @return 目标深度（1..6）
     */
    public static int validateMoveAndDepth(String nodeId, String targetParentId,
                                            Map<String, String> parentLinks, int maxSubtreeOffset) {
        if (targetParentId == null) {
            int depth = 1;
            if (depth + maxSubtreeOffset > MAX_DEPTH) {
                throw new Violation(400, "ACCOUNTING_GROUP_DEPTH_EXCEEDED",
                        "核算组层级深度不能超过 " + MAX_DEPTH + " 级");
            }
            return depth;
        }
        if (nodeId != null && nodeId.equalsIgnoreCase(targetParentId)) {
            throw new Violation(400, "ACCOUNTING_GROUP_CYCLE", "不能将核算组设为自身上级");
        }
        int parentDepth = 0;
        String cursor = targetParentId;
        while (cursor != null) {
            if (nodeId != null && nodeId.equalsIgnoreCase(cursor)) {
                throw new Violation(400, "ACCOUNTING_GROUP_CYCLE", "不能将核算组移动到其下级节点下");
            }
            parentDepth++;
            if (parentDepth > MAX_DEPTH) {
                throw new Violation(400, "ACCOUNTING_GROUP_DEPTH_EXCEEDED",
                        "核算组层级深度不能超过 " + MAX_DEPTH + " 级");
            }
            cursor = parentLinks.get(cursor);
        }
        int targetDepth = parentDepth + 1;
        if (targetDepth + maxSubtreeOffset > MAX_DEPTH) {
            throw new Violation(400, "ACCOUNTING_GROUP_DEPTH_EXCEEDED",
                    "移动后子树深度超过最大限制 " + MAX_DEPTH + " 级");
        }
        return targetDepth;
    }

    /** 计算从根到当前节点的全路径显示文本。 */
    public static String buildPath(List<String> ancestorNamesInclusive) {
        return String.join(" / ", ancestorNamesInclusive);
    }
}
