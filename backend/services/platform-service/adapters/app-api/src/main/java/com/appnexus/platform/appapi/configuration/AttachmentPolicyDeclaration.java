package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 附件上传策略的唯一声明，管理与执行范围均为当前租户。 */
@Component
public final class AttachmentPolicyDeclaration implements Provider {
    private static final Set<String> RESPONSE=Set.of("typeKey","enabled","maxBytes","version","hardLimitBytes","extensions",
            "audit.createdBy","audit.updatedBy","audit.createdAt","audit.updatedAt");
    private static final ObjectFieldModel MODEL=new ObjectFieldModel(Map.ofEntries(
            field("id","UUID","tenant_attachment_upload_policy.id","租户规则记录 UUID"),
            field("tenantId","UUID","tenant_attachment_upload_policy.tenant_id","可信租户 UUID"),
            field("default.id","LONG","platform_attachment_upload_policy.id","数据库自增主键"),
            field("typeKey","TEXT","tenant_attachment_upload_policy.type_key","稳定文件类型键；没有租户覆盖时取 platform_attachment_upload_policy.type_key"),
            field("enabled","BOOLEAN","tenant_attachment_upload_policy.enabled","本租户是否允许新上传；没有租户覆盖时取 platform_attachment_upload_policy.enabled"),
            field("maxBytes","LONG","tenant_attachment_upload_policy.max_bytes","单文件上限，单位字节；没有租户覆盖时取 platform_attachment_upload_policy.max_bytes"),
            field("version","LONG","tenant_attachment_upload_policy.version","乐观锁版本，首次修改为 1；无覆盖时为零"),
            field("audit.createdBy","UUID","tenant_attachment_upload_policy.created_by","创建账号，系统无账号时为空"),
            field("audit.createdAt","TIMESTAMP","tenant_attachment_upload_policy.created_at","数据库生成的 UTC 创建时间"),
            field("audit.updatedBy","UUID","tenant_attachment_upload_policy.updated_by","最近修改账号，系统无账号时为空"),
            field("audit.updatedAt","TIMESTAMP","tenant_attachment_upload_policy.updated_at","数据库生成的 UTC 最近修改时间"),
            field("default.typeKey","TEXT","platform_attachment_upload_policy.type_key","稳定文件类型键"),
            field("default.enabled","BOOLEAN","platform_attachment_upload_policy.enabled","是否允许新上传"),
            field("default.maxBytes","LONG","platform_attachment_upload_policy.max_bytes","单文件最大字节数"),
            field("default.version","LONG","platform_attachment_upload_policy.version","规则乐观锁版本，从零开始"),
            field("default.audit.createdBy","UUID","platform_attachment_upload_policy.created_by","创建账号，系统初始化为空"),
            field("default.audit.createdAt","TIMESTAMP","platform_attachment_upload_policy.created_at","数据库生成的UTC创建时间"),
            field("default.audit.updatedBy","UUID","platform_attachment_upload_policy.updated_by","最近修改账号，系统初始化为空"),
            field("default.audit.updatedAt","TIMESTAMP","platform_attachment_upload_policy.updated_at","数据库生成的UTC最近修改时间"),
            field("hardLimitBytes","LONG","AttachmentFileType.hardLimitBytes","系统文件类型字节上限"),
            field("extensions","TEXT_LIST","AttachmentFileType","当前类型对应的文件扩展名")),Map.of("list",new ObjectFieldModel.Access(RESPONSE,Set.of()),
                    "update",new ObjectFieldModel.Access(RESPONSE,Set.of("enabled","maxBytes","version"))));

    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source,String origin) {
        return Map.entry(key,new ObjectFieldModel.Field(type,source+"，"+origin));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel schema(){return MODEL;}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}

        /** @return 附件规则租户操作及资源声明 */
        @Override
        public Descriptor descriptor() {
                return new Descriptor("AttachmentUploadPolicy", "附件上传策略", "Attachment upload policy",
                                "configuration", 2, Category.CONFIGURATION, List.of(), List.of(
                                                operation("AttachmentUploadPolicy", "list", "查看附件策略",
                                                                "Read attachment policies",
                                                                "configuration.tenantattachmentpolicy:read",
                                                                new PageOperation("configuration/attachment-policies",
                                                                                "/configuration/attachment-policies",
                                                                                "查看附件策略", "Read attachment policies",
                                                                                "GET",
                                                                                "/api/configuration/attachment-policies")),
                                                operation("AttachmentUploadPolicy", "update", "修改附件策略",
                                                                "Update attachment policies",
                                                                "configuration.tenantattachmentpolicy:update",
                                                                new PageOperation("configuration/attachment-policies",
                                                                                "/configuration/attachment-policies",
                                                                                "修改附件策略", "Update attachment policies",
                                                                                "PUT",
                                                                                "/api/configuration/attachment-policies/{typeKey}"))),
                                new DataAccess("TENANT",
                                                List.of(new DataResource("configuration.tenantattachmentpolicy", "",
                                                                "附件上传规则", "Attachment upload rules", List.of())),
                                                Map.of()));
        }
}
