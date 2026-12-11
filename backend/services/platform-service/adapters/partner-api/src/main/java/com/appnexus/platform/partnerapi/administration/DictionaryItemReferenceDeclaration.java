package com.appnexus.platform.partnerapi.administration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.List;
import java.util.Set;
import java.util.Map;
import com.appnexus.platform.configuration.PartnerReferences;
import org.springframework.stereotype.Component;

/** 外部字典引用的机器 API 声明；客户端和固定租户边界由集成准入及原用例执行。 */
@Component
public final class DictionaryItemReferenceDeclaration implements Provider {
    /** 机器身份必须持有的 OAuth 授权；登记与读取沿用同一个已发布权限范围。 */
    static final String REQUIRED_AUTHORITY = "SCOPE_"+PartnerReferences.REQUIRED_SCOPE;

    /** @return 由固定 Controller 执行的操作契约，空能力集合表示无公共命令入口 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource(PartnerReferences.RESOURCE, "", "外部字典引用", "Dictionary item references", List.of())), Map.of());
        return new Descriptor("DictionaryItemReference", "外部字典引用", "Dictionary item reference", "configuration", 1,
                Category.LEDGER, List.of(), List.of(
                        operation("create", "登记字典引用", "Create dictionary item reference", REQUIRED_AUTHORITY),
                        operation("read", "查询字典引用", "Read dictionary item reference", REQUIRED_AUTHORITY)), access);
    }

    /** @return 合作方登记记录的全量列、输入与对外字段，内部自增主键独立于对外引用标识。 */
    @Override
    public java.util.Optional<ObjectFieldModel> fieldModel() {
        var fields = Map.ofEntries(
                column("recordId", "LONG", "id", "数据库自增"),
                column("id", "UUID", "reference_id", "服务端生成的对外引用标识"),
                column("clientId", "TEXT", "client_id", "已认证客户端"),
                column("tenantId", "UUID", "tenant_id", "认证上下文固定租户"),
                column("idempotencyKey", "TEXT", "idempotency_key", "Idempotency-Key 请求头"),
                column("requestHash", "BINARY", "request_hash", "服务端对规范化请求计算摘要"),
                column("itemId", "UUID", "item_id", "按租户和字典业务值定位"),
                column("referenceKey", "TEXT", "reference_key", "create 请求的 referenceKey"),
                column("createdBy", "UUID", "created_by", "审计账号，机器调用允许为空"),
                column("updatedBy", "UUID", "updated_by", "审计账号，机器调用允许为空"),
                column("createdAt", "TIMESTAMP", "created_at", "数据库 UTC 时间"),
                column("updatedAt", "TIMESTAMP", "updated_at", "数据库 UTC 时间"),
                usage("id", "LONG", "id", "数据库自增"),
                usage("tenantId", "UUID", "tenant_id", "认证上下文固定租户"),
                usage("itemId", "UUID", "item_id", "用例解析的字典项"),
                usage("consumer", "TEXT", "consumer", "已认证客户端"),
                usage("referenceKey", "TEXT", "reference_key", "已验证的 create 请求引用键"),
                usage("createdBy", "UUID", "created_by", "机器登记无账号"),
                usage("updatedBy", "UUID", "updated_by", "机器登记无账号"),
                usage("createdAt", "TIMESTAMP", "created_at", "数据库 UTC 时间"),
                usage("updatedAt", "TIMESTAMP", "updated_at", "数据库 UTC 时间"),
                Map.entry("dictionaryCode", new ObjectFieldModel.Field("TEXT", "create 请求的 dictionaryCode")),
                Map.entry("itemValue", new ObjectFieldModel.Field("TEXT", "create 请求的 itemValue")));
        var readable = Set.of("id", "referenceKey");
        return java.util.Optional.of(new ObjectFieldModel(fields, Map.of(
                "create", new ObjectFieldModel.Access(readable, Set.of("dictionaryCode", "itemValue", "referenceKey")),
                "read", new ObjectFieldModel.Access(readable, Set.of()))));
    }

    private static Map.Entry<String, ObjectFieldModel.Field> column(String key, String type, String column, String origin) {
        return Map.entry(key, new ObjectFieldModel.Field(type, "integration_reference_request." + column + "，" + origin));
    }

    private static Map.Entry<String, ObjectFieldModel.Field> usage(String key, String type, String column, String origin) {
        return Map.entry("usage." + key, new ObjectFieldModel.Field(type, "tenant_dictionary_item_reference." + column + "，" + origin));
    }

    private Operation operation(String code, String nameZh, String nameEn, String permission) {
        String id = "DictionaryItemReference." + code;
        var interaction = new InteractionContract(id, 1, "DictionaryItemReference", code, nameZh, nameEn,
                InteractionContract.Trigger.USER_ACTION, List.of());
        return new Operation(code, nameZh, nameEn, permission, id, null, List.of(), interaction);
    }
}
