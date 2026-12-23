package com.appnexus.printing.adapter.web;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import static com.appnexus.printing.adapter.web.PrintFieldProjection.field;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.appnexus.contracts.businessobject.BusinessObjectCommandRuntime;
import org.springframework.stereotype.Component;

/** 打印单据专用及公共入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class PrintDocumentDeclaration implements com.appnexus.contracts.businessobject.ObjectCommandProvider {
    /** 原 Provider 持有本对象的字段及打印契约值；输出上限与专用、公共入口共用。 */
    static final PrintFieldProjection FIELDS=fields();
    private static PrintFieldProjection fields(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("tenantId","UUID","print_document.tenant_id，可信租户归属"),
                field("id","UUID","print_document.id，录入单据 UUID，服务端生成"),
                field("sceneId","UUID","print_document.scene_id，所属场景 UUID，必填"),
                field("number","TEXT","print_document.number，用户填写单号，1—128 字符，场景内唯一"),
                field("data","JSON","print_document.data_json，按契约白名单校验的用户录入数据，最大 5 MB"),
                field("revision","LONG","print_document.revision，单据版本，默认 0，修改时递增"),
                field("audit.createdBy","UUID","print_document.created_by，可信创建账号，历史未知保留空值"),
                field("createdAt","TIMESTAMP","print_document.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","print_document.updated_by，可信修改账号，历史未知保留空值"),
                field("updatedAt","TIMESTAMP","print_document.updated_at，数据库 UTC 修改时间")));
        for(String name:List.of("createdBy","createdAt","updatedBy","updatedAt","createdByName","updatedByName"))
            fields.putIfAbsent("audit."+name,new ObjectFieldModel.Field(name.endsWith("At")?"TIMESTAMP":name.endsWith("By")?"UUID":"TEXT","RecordAuditSource 根据记录 ID 返回的受控 "+name));
        fields.put("sceneName",new ObjectFieldModel.Field("TEXT","print_scene.name，按单据的 scene_id 关联"));
        fields.put("deviceId",new ObjectFieldModel.Field("UUID","打印请求选择的设备，经场景和打印用例复核"));
        fields.put("outputType",new ObjectFieldModel.Field("ENUM","打印请求选择的任务输出类型"));
        fields.put("copies",new ObjectFieldModel.Field("INTEGER","打印请求的份数"));
        var job=PrintJobDeclaration.FIELDS;
        var printed=new java.util.HashSet<String>();var json=new java.util.HashSet<>(Set.of("data"));
        for(String key:job.model.operations().get("reprint").readable()){
            var original=job.model.fields().get(key);fields.put("job."+key,new ObjectFieldModel.Field(original.type(),"PrintJob."+key+"，"+original.source()));
            printed.add("job."+key);
            if(key.equals("dataSnapshot")||key.equals("result"))json.add("job."+key);
        }
        var row=Set.of("id","sceneId","sceneName","number","data","revision","createdAt");
        var list=new java.util.HashSet<>(row);fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        var ops=Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"create",new ObjectFieldModel.Access(row,Set.of("sceneId","number","data")),
                "print",new ObjectFieldModel.Access(printed,Set.of("deviceId","outputType","copies")));
        var aliases=new java.util.HashMap<>(job.aliases());aliases.put("data_json","data");aliases.put("scene_name","sceneName");aliases.put("scene_id","sceneId");
        return new PrintFieldProjection(new ObjectFieldModel(fields,ops),aliases,json);
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(FIELDS.model);}

    private final org.springframework.beans.factory.ObjectProvider<PrintDocumentCommandRuntime> commands;

    /** @param commands 延迟取得固定打印命令端口，避免打印目录与对象声明循环装配 */
    public PrintDocumentDeclaration(org.springframework.beans.factory.ObjectProvider<PrintDocumentCommandRuntime> commands){
        this.commands=commands;
    }

    @Override public Set<String> commandOperations(){return Set.of("list","create","print");}
    @Override public BusinessObjectCommandRuntime commandRuntime(){return commands.getIfAvailable();}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("print.document", "", "打印单据", "Print documents", List.of())), Map.of());
        return new Descriptor("PrintDocument", "打印单据", "Print Document", "print", 2, Category.TRANSACTION, List.of(), List.of(
                operation("PrintDocument", "create", "打印单据：新增", "Create print document", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "打印单据：新增", "Create print document", "POST", "/api/printing/documents")),
                operation("PrintDocument", "print", "打印单据：打印", "Print document", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "打印单据：打印", "Print document", "POST", "/api/printing/documents/{id}/print")),
                operation("PrintDocument", "list", "查询打印单据", "List print documents", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "查询打印单据", "List print documents", "GET", "/api/printing/documents"))), access);
    }
}
