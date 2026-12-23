package com.appnexus.printing.adapter.web;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import static com.appnexus.printing.adapter.web.PrintFieldProjection.field;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.appnexus.contracts.businessobject.BusinessObjectCommandRuntime;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** 打印任务专用及公共入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class PrintJobDeclaration implements com.appnexus.contracts.businessobject.ObjectCommandProvider {
    /** 原 Provider 持有本对象的字段及打印契约值；输出上限与专用、公共入口共用。 */
    static final PrintFieldProjection FIELDS=fields();
    private static PrintFieldProjection fields(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("tenantId","UUID","print_job.tenant_id，可信租户归属"),
                field("id","UUID","print_job.id，业务端口持久化记录"),
                field("requestId","UUID","print_job.request_id，同租户同操作者写请求幂等键"),
                field("actorId","UUID","print_job.actor_id，业务端口持久化记录"),
                field("sourceType","TEXT","print_job.source_type，业务对象类型"),
                field("sourceId","TEXT","print_job.source_id，业务对象标识"),
                field("templateId","UUID","print_job.template_id，业务端口持久化记录"),
                field("templateVersion","INTEGER","print_job.template_version，业务端口持久化记录"),
                field("outputType","TEXT","print_job.output_type，PDF 或 PRINTER"),
                field("deviceId","UUID","print_job.device_id，业务端口持久化记录"),
                field("copies","INTEGER","print_job.copies，打印份数，1—99"),
                field("dataSnapshot","JSON","print_job.data_snapshot，业务服务按 PRINT 用途授权后的不可变数据快照"),
                field("state","TEXT","print_job.state，QUEUED、CLAIMED、SUBMITTED、SUCCEEDED、FAILED、UNKNOWN 或 CANCELLED"),
                field("attempt","INTEGER","print_job.attempt，业务端口持久化记录"),
                field("claimedBy","TEXT","print_job.claimed_by，业务端口持久化记录"),
                field("claimPrincipal","TEXT","print_job.claim_principal，领取时认证的账号 UUID 或机密客户端标识；仅来自可信打印上下文，旧领取为空"),
                field("claimExpiresAt","TIMESTAMP","print_job.claim_expires_at，业务端口持久化记录"),
                field("result","JSON","print_job.result_json，业务端口持久化记录"),
                field("parentJobId","UUID","print_job.parent_job_id，业务端口持久化记录"),
                field("reason","TEXT","print_job.reprint_reason，业务端口持久化记录"),
                field("createdAt","TIMESTAMP","print_job.created_at，数据库 UTC 创建时间"),
                field("updatedAt","TIMESTAMP","print_job.updated_at，数据库 UTC 修改时间"),
                field("dataContractSchema","JSON","print_job.data_contract_schema，输出采用的契约快照；重印保持原快照，历史任务为空"),
                field("audit.createdBy","UUID","print_job.created_by，可信创建账号，历史未知保留空值"),
                field("audit.updatedBy","UUID","print_job.updated_by，可信修改账号，历史未知保留空值"),
                field("artifact.tenantId","UUID","print_job_artifact.tenant_id，可信租户归属"),
                field("artifact.jobId","UUID","print_job_artifact.job_id，所属 PDF 任务 UUID，必填，租户内唯一"),
                field("artifact.pdfBytes","TEXT","print_job_artifact.pdf_bytes，代理生成的 PDF 原文，最大 10485760 字节，无默认值"),
                field("artifact.audit.createdAt","TIMESTAMP","print_job_artifact.created_at，数据库 UTC 创建时间"),
                field("artifact.audit.createdBy","UUID","print_job_artifact.created_by，可信创建账号，历史未知保留空值"),
                field("artifact.audit.updatedBy","UUID","print_job_artifact.updated_by，可信修改账号，历史未知保留空值"),
                field("artifact.audit.updatedAt","TIMESTAMP","print_job_artifact.updated_at，数据库 UTC 修改时间"),
                field("artifact.id","LONG","print_job_artifact.id，数据库生成的记录主键")));
        for(String name:List.of("createdBy","createdAt","updatedBy","updatedAt","createdByName","updatedByName"))
            fields.putIfAbsent("audit."+name,new ObjectFieldModel.Field(name.endsWith("At")?"TIMESTAMP":name.endsWith("By")?"UUID":"TEXT","RecordAuditSource 根据记录 ID 返回的受控 "+name));
        fields.put("templateName",new ObjectFieldModel.Field("TEXT","print_template.name，同租户任务列表联查"));
        fields.put("deviceName",new ObjectFieldModel.Field("TEXT","print_device.name，同租户任务列表联查"));
        fields.put("template",new ObjectFieldModel.Field("JSON","print_template_version.template_json，已领取作业冻结的打印模板"));
        fields.put("systemName",new ObjectFieldModel.Field("TEXT","print_device.system_name，领取作业的目标设备系统名"));
        fields.put("capabilities",new ObjectFieldModel.Field("JSON","print_device.capabilities_json，已授权设备的能力描述"));
        fields.put("agent",new ObjectFieldModel.Field("TEXT","请求中声明的代理实例，原用例校验与领取租约一致"));
        fields.put("site",new ObjectFieldModel.Field("TEXT","代理领取时提交的已授权站点"));
        var job=new java.util.HashSet<>(Set.of("id","sourceType","sourceId","templateId","templateVersion","outputType","deviceId","copies",
                "state","attempt","result","parentJobId","reason","createdAt","updatedAt"));
        var list=new java.util.HashSet<>(job);list.addAll(Set.of("templateName","deviceName"));
        fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        job.add("dataSnapshot");
        var ops=Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"reprint",new ObjectFieldModel.Access(job,Set.of("reason")),
                "claim",new ObjectFieldModel.Access(Set.of("id","outputType","copies","dataSnapshot","template","systemName","capabilities"),Set.of("agent","site")),
                "receipt",new ObjectFieldModel.Access(job,Set.of("state","agent","result")),
                "uploadPdf",new ObjectFieldModel.Access(job,Set.of("agent","artifact.pdfBytes")),
                "downloadPdf",new ObjectFieldModel.Access(Set.of("artifact.pdfBytes"),Set.of()));
        return new PrintFieldProjection(new ObjectFieldModel(fields,ops),Map.ofEntries(Map.entry("source_type","sourceType"),Map.entry("source_id","sourceId"),
                Map.entry("template_id","templateId"),Map.entry("template_version","templateVersion"),Map.entry("output_type","outputType"),
                Map.entry("device_id","deviceId"),Map.entry("data_snapshot","dataSnapshot"),Map.entry("result_json","result"),Map.entry("parent_job_id","parentJobId"),
                Map.entry("reprint_reason","reason"),Map.entry("created_at","createdAt"),Map.entry("updated_at","updatedAt"),Map.entry("template_name","templateName"),
                Map.entry("device_name","deviceName"),Map.entry("template_json","template"),Map.entry("system_name","systemName"),Map.entry("capabilities_json","capabilities")),
                Set.of("result","dataSnapshot","template","capabilities"));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(FIELDS.model);}

    private final ObjectProvider<PrintJobCommandRuntime> commands;

    /** @param commands 延迟取得复用原业务端口的人员命令执行器 */
    public PrintJobDeclaration(ObjectProvider<PrintJobCommandRuntime> commands){
        this.commands=commands;
    }

    @Override public Set<String> commandOperations(){return Set.of("list","reprint");}
    @Override public BusinessObjectCommandRuntime commandRuntime(){return commands.getIfAvailable();}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("print.job", "", "打印任务", "Print jobs", List.of()),
                new DataResource("print.job.artifact", "print.job", "打印产物", "Print artifacts", List.of()),
                new DataResource("print.job.receipt", "print.job", "打印回执", "Print receipts", List.of())), Map.of());
        return new Descriptor("PrintJob", "打印任务", "Print Job", "print", 2, Category.LEDGER, List.of(), List.of(
                operation("PrintJob", "list", "打印任务：查看列表", "View print jobs", "print.job:read",
                        new PageOperation("print/index", "/print/management", "打印任务：查看列表", "View print jobs", "GET", "/api/printing/jobs")),
                operation("PrintJob", "reprint", "重新打印", "Reprint", "print.job:reprint",
                        new PageOperation("print/index", "/print/management", "重新打印", "Reprint", "POST", "/api/printing/jobs/{id}/reprint")),
                operation("PrintJob", "downloadPdf", "打印任务：下载 PDF", "Download print artifact", "print.job:read",
                        new PageOperation("print/index", "/print/management", "打印任务：下载 PDF", "Download print artifact", "GET", "/api/printing/jobs/{id}/pdf")),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("PrintJob", "claim", "领取打印任务", "Claim print job", ""),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("PrintJob", "receipt", "回报打印任务结果", "Report print job receipt", ""),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("PrintJob", "uploadPdf", "上传打印产物", "Upload print artifact", "")), access);
    }
}
