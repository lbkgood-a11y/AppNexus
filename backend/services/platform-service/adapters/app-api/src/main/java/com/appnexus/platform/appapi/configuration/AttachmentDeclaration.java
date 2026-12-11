package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import tools.jackson.databind.json.JsonMapper;
import com.appnexus.platform.configuration.AttachmentRecords;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 附件资料与受控操作的唯一声明，租户台账使用独立权限。 */
@Component
public final class AttachmentDeclaration implements Provider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var fields=new java.util.LinkedHashMap<String,ObjectFieldModel.Field>(Map.ofEntries(
            Map.entry("id",new ObjectFieldModel.Field("UUID","platform_attachment.id，上传时由服务端生成")),
            Map.entry("tenantId",new ObjectFieldModel.Field("UUID","platform_attachment.tenant_id，来自可信所有者上下文")),
            Map.entry("businessId",new ObjectFieldModel.Field("TEXT","platform_attachment.business_id，上传请求的关联标识")),
            Map.entry("fileName",new ObjectFieldModel.Field("TEXT","platform_attachment.file_name，解码并校验的文件名")),
            Map.entry("sizeBytes",new ObjectFieldModel.Field("LONG","platform_attachment.size_bytes，服务端实际读取的字节数")),
            Map.entry("typeKey",new ObjectFieldModel.Field("TEXT","platform_attachment.type_key，内容检查确定的受控文件类型")),
            Map.entry("mediaType",new ObjectFieldModel.Field("TEXT","platform_attachment.media_type，基于检测类型生成")),
            Map.entry("contentSha256",new ObjectFieldModel.Field("BINARY","platform_attachment.content_sha256，服务端读取流时计算")),
            Map.entry("storagePath",new ObjectFieldModel.Field("TEXT","platform_attachment.storage_path，服务端存储适配器定位路径")),
            Map.entry("status",new ObjectFieldModel.Field("TEXT","platform_attachment.upload_status，受控写入状态")),
            Map.entry("writeToken",new ObjectFieldModel.Field("UUID","platform_attachment.write_token，上传所有权令牌")),
            Map.entry("idempotencyKey",new ObjectFieldModel.Field("UUID","platform_attachment.idempotency_key，Idempotency-Key 请求头")),
            Map.entry("createdBy",new ObjectFieldModel.Field("UUID","platform_attachment.created_by，可信创建账号")),
            Map.entry("createdAt",new ObjectFieldModel.Field("TIMESTAMP","platform_attachment.created_at，数据库 UTC 时间")),
            Map.entry("updatedBy",new ObjectFieldModel.Field("UUID","platform_attachment.updated_by，可信修改账号")),
            Map.entry("updatedAt",new ObjectFieldModel.Field("TIMESTAMP","platform_attachment.updated_at，数据库 UTC 时间"))));
        fields.put("content",new ObjectFieldModel.Field("BINARY_STREAM","上传的原始请求体，检查通过后由 AttachmentBlobStorage 保存；授权后下载可用原件"));
        var item=Set.of("id","tenantId","businessId","fileName","sizeBytes","mediaType","status","createdBy","createdAt","updatedBy","updatedAt");
        var policy=AttachmentPolicyDeclaration.schema();
        var rules=new java.util.HashSet<String>();
        for(String key:policy.operations().get("list").readable()){
            var field=policy.fields().get(key);
            fields.put("rule."+key,new ObjectFieldModel.Field(field.type(),"AttachmentUploadPolicy."+key+"，当前租户有效上传规则"));
            rules.add("rule."+key);
        }
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(item,Set.of()),
                "ledger",new ObjectFieldModel.Access(item,Set.of()),"rules",new ObjectFieldModel.Access(rules,Set.of()),
                "upload",new ObjectFieldModel.Access(item,Set.of("businessId","fileName","idempotencyKey","content")),
                "download",new ObjectFieldModel.Access(Set.of("content","fileName","sizeBytes"),Set.of())));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static ObjectFieldModel.Access access(String operation){return MODEL.operations().get(operation);}
    static Map<String,Object> item(String operation,AttachmentRecords.Item item,JsonMapper json){
        return access(operation).project(json.convertValue(item,Map.class),"");
    }
    static Map<String,Object> page(String operation,AttachmentRecords.Page page,JsonMapper json){
        return Map.of("total",page.total(),"rows",page.rows().stream().map(row->item(operation,row,json)).toList());
    }

    /** @return 附件资料字段、专用操作及本租户数据资源 */
    @Override
    public Descriptor descriptor() {
        return new Descriptor("ManagedAttachment", "附件资料", "Attachment record", "configuration", 3,
                Category.CONFIGURATION, List.of(
                    new Field("businessId", "业务关联 ID", "Business ID", "TEXT", "", true),
                    new Field("fileName", "附件名称", "File name", "TEXT", "", true),
                    new Field("sizeBytes", "附件大小", "File size", "NUMBER", "bytes", true)),
                List.of(
                    operation("ManagedAttachment", "list", "查询关联附件", "List related attachments",
                            "configuration.attachment:read"),
                    operation("ManagedAttachment", "rules", "查看上传规则", "View upload rules",
                            "configuration.attachment:upload"),
                    operation("ManagedAttachment", "upload", "上传附件", "Upload attachment",
                            "configuration.attachment:upload"),
                    operation("ManagedAttachment", "ledger", "查看租户附件台账", "View tenant attachment ledger",
                            "configuration.attachment:ledger",
                            new PageOperation("configuration/attachments", "/configuration/attachments", "查看租户附件台账",
                                    "View tenant attachment ledger", "GET", "/api/configuration/attachment-ledger")),
                    operation("ManagedAttachment", "download", "下载台账附件", "Download ledger attachment",
                            "configuration.attachment:ledger",
                            new PageOperation("configuration/attachments", "/configuration/attachments", "下载台账附件",
                                    "Download ledger attachment", "GET", "/api/configuration/attachment-ledger/{id}/download"))),
                new DataAccess("TENANT", List.of(new DataResource("configuration.attachment", "",
                        "附件资料", "Attachment records", List.of())), Map.of()));
    }
}
