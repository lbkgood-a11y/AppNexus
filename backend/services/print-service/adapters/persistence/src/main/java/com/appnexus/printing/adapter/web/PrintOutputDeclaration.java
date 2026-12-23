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

/** 打印输出专用及公共入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class PrintOutputDeclaration implements com.appnexus.contracts.businessobject.ObjectCommandProvider {
    /** 原 Provider 持有本对象的字段及打印契约值；输出上限与专用、公共入口共用。 */
    static final PrintFieldProjection FIELDS=fields();
    private static PrintFieldProjection fields(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("tenantId","UUID","print_output_request.tenant_id，可信租户归属"),
                field("id","UUID","print_output_request.id，输出请求 UUID，无默认值"),
                field("owner","TEXT","print_output_request.owner，认证人员或外部客户端标识，不接受请求正文指定"),
                field("requestId","UUID","print_output_request.request_id，调用方幂等 UUID，同主体内唯一"),
                field("payloadHash","TEXT","print_output_request.payload_hash，请求规范 JSON 的 SHA-256，拒绝同键异参"),
                field("mode","TEXT","print_output_request.mode，SILENT 直接入队，PREVIEW 生成 PDF 后等待确认"),
                field("jobId","UUID","print_output_request.job_id，初始打印或 PDF 任务 UUID"),
                field("deviceId","UUID","print_output_request.device_id，目标打印机，预览阶段允许缺省，确认时必填"),
                field("copies","INTEGER","print_output_request.copies，实际打印份数，1—99"),
                field("confirmedJobId","UUID","print_output_request.confirmed_job_id，确认后唯一打印任务，禁止重复确认出纸"),
                field("audit.createdAt","TIMESTAMP","print_output_request.created_at，数据库 UTC 创建时间"),
                field("audit.createdBy","UUID","print_output_request.created_by，可信创建账号，历史未知保留空值"),
                field("audit.updatedBy","UUID","print_output_request.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","print_output_request.updated_at，数据库 UTC 修改时间")));

        fields.put("state",new ObjectFieldModel.Field("ENUM","print_job.state，输出对应任务的当前状态"));
        fields.put("pdfReady",new ObjectFieldModel.Field("BOOLEAN","print_job_artifact 中是否存在本输出任务的 PDF"));
        fields.put("rendererOnline",new ObjectFieldModel.Field("BOOLEAN","PrintOutputService.status 根据已登记渲染设备在线状态计算"));
        fields.put("deliveryState",new ObjectFieldModel.Field("ENUM","print_job.state，确认后的实际交付任务状态"));
        fields.put("previewUrl",new ObjectFieldModel.Field("TEXT","按当前输出 id 生成的受控管理页面入口"));
        fields.put("content",new ObjectFieldModel.Field("BINARY_STREAM","print_job_artifact.pdf_bytes，输出用例授权后提供 PDF"));
        fields.put("sceneCode",new ObjectFieldModel.Field("TEXT","externalSubmit 请求中的已授权场景编码"));
        fields.put("sourceId",new ObjectFieldModel.Field("TEXT","externalSubmit 请求中的来源记录标识"));
        fields.put("data",new ObjectFieldModel.Field("JSON","externalSubmit 请求的快照，按该场景和已发布模板的数据契约校验"));
        fields.put("dataContract",new ObjectFieldModel.Field("TEXT","externalSubmit 请求与场景复核的契约编码"));
        for(String key:List.of("layer","status","reason"))fields.put("check."+key,new ObjectFieldModel.Field("TEXT","PrintOutputService.preflight 分层检查的 "+key));
        var status=Set.of("id","mode","jobId","confirmedJobId","deviceId","copies","state","pdfReady","rendererOnline","deliveryState","previewUrl");
        var ops=Map.of("inspect",new ObjectFieldModel.Access(Set.of("check.layer","check.status","check.reason"),Set.of("mode","deviceId")),
                "create",new ObjectFieldModel.Access(status,Set.of("mode","deviceId","copies")),
                "confirm",new ObjectFieldModel.Access(status,Set.of("deviceId")),
                "externalSubmit",new ObjectFieldModel.Access(status,Set.of("sceneCode","sourceId","data","mode","deviceId","copies","dataContract")),
                "readStatus",new ObjectFieldModel.Access(status,Set.of()),"preview",new ObjectFieldModel.Access(Set.of("content"),Set.of()));
        return new PrintFieldProjection(new ObjectFieldModel(fields,ops),Map.of(),Set.of("data"));
    }
    /** 预检只投影既有分层检查的层、状态和稳定原因，不返回业务数据或设备配置。 */
    static List<Map<String,Object>> checks(List<com.appnexus.printing.api.PrintData.TargetCheck> values){
        return values.stream().map(value->FIELDS.row("inspect",Map.of("layer",value.layer(),"status",value.status(),"reason",value.reason()),"check.")).toList();
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(FIELDS.model);}

    /** 原人员确认路由在外部主路由后登记，保留原入口标识及启停关系。 */
    public static final String PERSON_CONFIRM_ENTRY="PrintOutput.confirm@entry1";

    /** 人员状态查询入口，原共享操作和外部 HTTP 路由标识保持。 */
    public static final String PERSON_STATUS_ENTRY="PrintOutput.readStatus@personnel";

    private final ObjectProvider<PrintOutputCommandRuntime> commands;

    /** @param commands 延迟取得复用原业务端口的人员命令执行器 */
    public PrintOutputDeclaration(ObjectProvider<PrintOutputCommandRuntime> commands){
        this.commands=commands;
    }

    @Override public Set<String> commandOperations(){return Set.of("inspect","readStatus","create","confirm");}
    @Override public BusinessObjectCommandRuntime commandRuntime(){return commands.getIfAvailable();}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("print.output", "", "打印输出", "Print outputs", List.of())), Map.of());
        return new Descriptor("PrintOutput", "打印输出", "Print Output", "print", 2, Category.TRANSACTION, List.of(), List.of(
                operation("PrintOutput", "inspect", "打印输出：检查依赖", "Inspect printing dependencies", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "打印输出：检查依赖", "Inspect printing dependencies", "GET", "/api/printing/documents/{id}/preflight")),
                operation("PrintOutput", "create", "打印输出：新增", "Create output", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "打印输出：新增", "Create output", "POST", "/api/printing/documents/{id}/outputs")),
                operation("PrintOutput", "confirm", "打印输出：确认输出", "Confirm output", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "打印输出：确认输出", "Confirm output", "POST", "/api/printing/external/outputs/{id}/confirm"),
                        new PageOperation("print/index", "/print/management", "打印输出：确认输出", "Confirm output", "POST", "/api/printing/outputs/{id}/confirm")),
                operation("PrintOutput", "preview", "打印输出：预演", "View print preview", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "打印输出：预演", "View print preview", "GET", "/api/printing/external/outputs/{id}/pdf"),
                        new PageOperation("print/index", "/print/management", "打印输出：预演", "View print preview", "GET", "/api/printing/outputs/{id}/pdf")),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("PrintOutput", "externalSubmit", "提交外部打印输出", "Submit external print output", ""),
                // 读取权限供人员命令准入使用，原共享 HTTP 映射仍按各调用主体执行原用例授权。
                new Operation("readStatus","查询打印输出状态","Read print output status","print.job:read",
                    "PrintOutput.readStatus",null,List.of(new OperationAlias(PERSON_STATUS_ENTRY,
                        new PageOperation("print/index","/print/management","查询打印输出状态","Read print output status",
                            "GET","/api/printing/outputs/{id}"))),
                    new com.appnexus.contracts.businessobject.InteractionContract(
                        "PrintOutput.readStatus",1,"PrintOutput","readStatus","查询打印输出状态","Read print output status",
                        com.appnexus.contracts.businessobject.InteractionContract.Trigger.USER_ACTION,List.of()))), access);
    }
}
