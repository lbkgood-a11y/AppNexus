package com.appnexus.platform.businessobject;

import com.appnexus.contracts.businessobject.BusinessCoding.Rule;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Access;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Field;
import java.util.*;

/** 编码规则和编码器的原 Provider 与两个 HTTP/命令适配器共用字段声明。 */
public final class CodingFieldModels {
    private CodingFieldModels() {}
    private static final Set<String> RULE_PATHS=Set.of("rule.reset","rule.zoneId","rule.segments.kind","rule.segments.value","rule.segments.width");
    /** 不可变规则版本的独立目录模型。 */
    public static final ObjectFieldModel RULE=rules();
    /** 租户编码器主表、并发计数器和发号回执模型。 */
    public static final ObjectFieldModel ENCODER=encoders();

    private static Map.Entry<String,Field> field(String key,String type,String source){return Map.entry(key,new Field(type,source));}

    private static ObjectFieldModel rules(){
        Map<String,Field> fields=new LinkedHashMap<>(Map.ofEntries(
            field("tenantId","UUID","coding_rule_version.tenant_id，可信租户UUID，必填，不接受客户端覆盖"),
            field("ruleKey","TEXT","coding_rule_version.rule_key，租户内规则标识，字母开头，最长40字符"),
            field("ruleVersion","LONG","coding_rule_version.rule_version，不可变版本号，从1递增；绑定不会自动升级"),
            field("name","TEXT","coding_rule_version.name，规则版本名称，1至100字符，必填"),
            field("definitionJson","JSON","coding_rule_version.rule_json，固定文本、服务端日期及流水分段，最大输出128字符，不可原地更新"),
            field("createdBy","UUID","coding_rule_version.created_by，可信实际创建账号UUID；历史未知保留NULL"),
            field("createdAt","TIMESTAMP","coding_rule_version.created_at，数据库生成的UTC创建时间，微秒；历史未知保留NULL"),
            field("updatedBy","UUID","coding_rule_version.updated_by，可信实际修改账号UUID；不可变版本与创建信息一致，历史未知保留NULL"),
            field("updatedAt","TIMESTAMP","coding_rule_version.updated_at，数据库生成的UTC修改时间，微秒；历史未知保留NULL"),
            field("id","LONG","coding_rule_version.id，数据库自增主键")));
        for(String path:RULE_PATHS) fields.put(path,new Field(path.endsWith(".width")?"INTEGER":"TEXT",
                "coding_rule_version.rule_json，BusinessCoding.Rule 的 "+path));
        fields.put("revision",new Field("LONG","save 请求预期的最新版本，首次使用 -1；服务端锁定最新 rule_version 后比较"));
        var read=new HashSet<>(RULE_PATHS);
        read.addAll(Set.of("ruleKey","ruleVersion","name","createdBy","updatedBy","createdAt","updatedAt"));
        var write=new HashSet<>(RULE_PATHS);write.addAll(Set.of("revision","name"));
        return new ObjectFieldModel(fields,Map.of("list",new Access(read,Set.of()),"save",new Access(Set.of(),write)));
    }

    private static ObjectFieldModel encoders(){
        Map<String,Field> fields=new LinkedHashMap<>(Map.ofEntries(
            field("tenantId","UUID","business_object_encoder.tenant_id，可信租户 UUID，必填，不接受客户端覆盖"),
            field("targetObjectType","TEXT","business_object_encoder.object_type，代码声明的业务对象类型，必填"),
            field("encoderKey","TEXT","business_object_encoder.encoder_key，对象内编码器键，1至40位字母数字及下划线，必填"),
            field("field","TEXT","business_object_encoder.field_key，已声明的业务编码字段，必填"),
            field("name","TEXT","business_object_encoder.name，编码器名称，1至100字符，必填"),
            field("enabled","BOOLEAN","business_object_encoder.enabled，是否允许新发号，默认启用；停用后拒绝请求重放"),
            field("revision","LONG","business_object_encoder.revision，乐观锁版本，默认0，每次配置修改加1"),
            field("createdBy","UUID","business_object_encoder.created_by，可信实际创建账号 UUID；系统执行允许为空"),
            field("createdAt","TIMESTAMP","business_object_encoder.created_at，数据库生成的 UTC 创建时间，微秒"),
            field("updatedBy","UUID","business_object_encoder.updated_by，可信最后修改账号 UUID；系统执行允许为空"),
            field("updatedAt","TIMESTAMP","business_object_encoder.updated_at，数据库生成的 UTC 修改时间，微秒，与业务同事务"),
            field("id","LONG","business_object_encoder.id，数据库自增主键"),
            field("counter.tenantId","UUID","business_object_code_counter.tenant_id，可信租户 UUID，必填"),
            field("counter.targetObjectType","TEXT","business_object_code_counter.object_type，所属业务对象类型，必填"),
            field("counter.encoderKey","TEXT","business_object_code_counter.encoder_key，所属编码器键，必填"),
            field("counter.periodKey","TEXT","business_object_code_counter.period_key，重置周期键，日yyyyMMdd、月yyyyMM、年yyyy或永久ALL"),
            field("counter.sequenceValue","LONG","business_object_code_counter.sequence_value，已分配流水号，默认0，首次发号为1，溢出拒绝，不循环"),
            field("counter.createdBy","UUID","business_object_code_counter.created_by，可信实际创建账号 UUID；系统执行允许为空"),
            field("counter.createdAt","TIMESTAMP","business_object_code_counter.created_at，数据库生成的 UTC 创建时间，微秒"),
            field("counter.updatedBy","UUID","business_object_code_counter.updated_by，可信最后修改账号 UUID；系统执行允许为空"),
            field("counter.updatedAt","TIMESTAMP","business_object_code_counter.updated_at，数据库生成的 UTC 修改时间，微秒，与发号同事务"),
            field("counter.id","LONG","business_object_code_counter.id，数据库自增主键"),
            field("issue.tenantId","UUID","business_object_code_issue.tenant_id，可信租户 UUID，必填"),
            field("issue.actorId","UUID","business_object_code_issue.actor_id，发号实际账号 UUID，来自可信会话"),
            field("issue.requestKey","UUID","business_object_code_issue.request_key，客户端本次请求 UUID，仅用于幂等，不作为身份凭证"),
            field("issue.targetObjectType","TEXT","business_object_code_issue.object_type，所属业务对象类型，必填"),
            field("issue.encoderKey","TEXT","business_object_code_issue.encoder_key，发号编码器键，必填"),
            field("issue.field","TEXT","business_object_code_issue.field_key，业务编码字段键，必填"),
            field("issue.code","TEXT","business_object_code_issue.code，已发放编码，同租户同对象同字段忽略大小写唯一；弃用不回收"),
            field("issue.createdBy","UUID","business_object_code_issue.created_by，可信实际创建账号 UUID；系统执行允许为空"),
            field("issue.createdAt","TIMESTAMP","business_object_code_issue.created_at，数据库生成的 UTC 创建时间，微秒"),
            field("issue.updatedBy","UUID","business_object_code_issue.updated_by，可信最后修改账号 UUID；系统执行允许为空"),
            field("issue.updatedAt","TIMESTAMP","business_object_code_issue.updated_at，数据库生成的 UTC 修改时间，微秒，与发号同事务"),
            field("issue.id","LONG","business_object_code_issue.id，数据库自增主键"),
            field("ruleKey","TEXT","business_object_encoder.rule_key，已选规则标识"),
            field("ruleVersion","LONG","business_object_encoder.rule_version，已选不可变规则版本")));
        var candidates=new HashSet<String>();
        for(String key:RULE.operations().get("list").readable()){
            var source=RULE.fields().get(key);
            fields.put("option."+key,new Field(source.type(),"CodingRule."+key+"；"+source.source()));
            candidates.add("option."+key);
        }
        var configurations=Set.of("encoderKey","field","name","ruleKey","ruleVersion","enabled","revision","createdBy","createdAt","updatedBy","updatedAt");
        return new ObjectFieldModel(fields,Map.of("list",new Access(configurations,Set.of()),"ruleOptions",new Access(candidates,Set.of()),
                "save",new Access(Set.of(),Set.of("revision","field","name","enabled","ruleKey","ruleVersion")),
                "fieldOptions",new Access(Set.of("encoderKey","name"),Set.of()),"issue",new Access(Set.of("issue.code"),Set.of())));
    }

    /**
     * @param model 原 Provider 持有的规则或编码器模型
     * @param operation 稳定操作编码
     * @param rows 已通过目标对象、租户及操作授权的目录结果
     * @return 原接口键名下的操作投影，规则分段只保留已登记子字段
     */
    public static List<Map<String,Object>> project(ObjectFieldModel model,String operation,List<Map<String,Object>> rows){
        var access=model.operations().get(operation);
        String prefix=operation.equals("ruleOptions")?"option.":"";
        return rows.stream().map(row->{
            var fields=new LinkedHashMap<>(row);
            if(fields.get("rule") instanceof Rule rule){
                Map<String,Object> content=new LinkedHashMap<>();
                content.put("zoneId",rule.zoneId());content.put("reset",rule.reset());
                content.put("segments",rule.segments().stream().map(segment->{
                    Map<String,Object> part=new LinkedHashMap<>();part.put("kind",segment.kind());
                    part.put("value",segment.value());part.put("width",segment.width());return part;
                }).toList());
                fields.put("rule",content);
            }
            return access.project(fields,prefix);
        }).toList();
    }
}