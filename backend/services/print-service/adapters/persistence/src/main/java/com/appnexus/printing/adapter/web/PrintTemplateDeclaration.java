package com.appnexus.printing.adapter.web;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import static com.appnexus.printing.adapter.web.PrintFieldProjection.field;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Set;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 打印模板专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class PrintTemplateDeclaration implements Provider {
    /** 原 Provider 持有本对象的字段及打印契约值；输出上限与专用、公共入口共用。 */
    static final PrintFieldProjection FIELDS=fields();
    private static PrintFieldProjection fields(){
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("tenantId","UUID","print_template.tenant_id，可信租户归属"),
                field("id","UUID","print_template.id，模板标识；服务端生成 UUID"),
                field("code","TEXT","print_template.code，租户内稳定编码，1—64 位"),
                field("name","TEXT","print_template.name，模板名称，1—128 位"),
                field("category","TEXT","print_template.category，A4、LABEL、WAYBILL 或 RECEIPT"),
                field("dataContract","TEXT","print_template.data_contract，业务服务注册的数据契约编码"),
                field("scope","JSON","print_template.scope_json，公司、组织、仓库、作业站和业务条件；缺省为空对象"),
                field("template","JSON","print_template.draft_json，当前受控 HiPrint 草稿，不允许脚本或外部资源"),
                field("revision","LONG","print_template.draft_revision，草稿乐观锁版本，从 0 递增"),
                field("publishedVersion","INTEGER","print_template.published_version，当前生效的不可变版本；未发布为空"),
                field("enabled","BOOLEAN","print_template.enabled，模板是否可参与匹配；默认启用"),
                field("audit.createdBy","UUID","print_template.created_by，可信创建账号，历史未知保留空值"),
                field("audit.updatedBy","UUID","print_template.updated_by，可信修改账号，历史未知保留空值"),
                field("createdAt","TIMESTAMP","print_template.created_at，数据库 UTC 创建时间"),
                field("updatedAt","TIMESTAMP","print_template.updated_at，数据库 UTC 修改时间"),
                field("history.tenantId","UUID","print_template_version.tenant_id，可信租户归属"),
                field("history.templateId","UUID","print_template_version.template_id，业务端口持久化记录"),
                field("history.version","INTEGER","print_template_version.version，业务端口持久化记录"),
                field("history.template","JSON","print_template_version.template_json，发布时固定的模板 JSON"),
                field("history.scope","JSON","print_template_version.scope_json，发布时固定的匹配范围"),
                field("history.dataContract","TEXT","print_template_version.data_contract，发布时固定的数据契约编码"),
                field("history.publishedBy","UUID","print_template_version.published_by，业务端口持久化记录"),
                field("history.publishedAt","TIMESTAMP","print_template_version.published_at，业务端口持久化记录"),
                field("history.dataContractSchema","JSON","print_template_version.data_contract_schema，发布时打印数据契约快照；历史版本为空"),
                field("history.audit.createdBy","UUID","print_template_version.created_by，可信创建账号，历史未知保留空值"),
                field("history.audit.createdAt","TIMESTAMP","print_template_version.created_at，数据库 UTC 创建时间"),
                field("history.audit.updatedBy","UUID","print_template_version.updated_by，可信修改账号，历史未知保留空值"),
                field("history.audit.updatedAt","TIMESTAMP","print_template_version.updated_at，数据库 UTC 修改时间"),
                field("history.id","LONG","print_template_version.id，数据库生成的记录主键")));
        for(String name:List.of("createdBy","createdAt","updatedBy","updatedAt","createdByName","updatedByName"))
            fields.putIfAbsent("audit."+name,new ObjectFieldModel.Field(name.endsWith("At")?"TIMESTAMP":name.endsWith("By")?"UUID":"TEXT","RecordAuditSource 根据记录 ID 返回的受控 "+name));
        fields.put("version",new ObjectFieldModel.Field("INTEGER","restore 请求所指的 print_template_version.version"));
        var input=Set.of("code","name","category","dataContract","scope","template","revision");
        var row=Set.of("id","code","name","category","dataContract","scope","template","revision","publishedVersion","enabled","createdAt","updatedAt");
        var list=new java.util.HashSet<>(row);fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(list::add);
        var history=Set.of("history.version","history.template","history.scope","history.dataContract","history.publishedBy","history.publishedAt");
        var ops=Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"read",new ObjectFieldModel.Access(list,Set.of()),
                "create",new ObjectFieldModel.Access(row,input),"update",new ObjectFieldModel.Access(row,input),
                "publish",new ObjectFieldModel.Access(row,Set.of("revision")),"versions",new ObjectFieldModel.Access(history,Set.of()),
                "restore",new ObjectFieldModel.Access(row,Set.of("revision","version")));
        return new PrintFieldProjection(new ObjectFieldModel(fields,ops),Map.ofEntries(
                Map.entry("data_contract","dataContract"),Map.entry("scope_json","scope"),Map.entry("draft_json","template"),
                Map.entry("template_json","template"),Map.entry("draft_revision","revision"),Map.entry("published_version","publishedVersion"),
                Map.entry("created_at","createdAt"),Map.entry("updated_at","updatedAt"),Map.entry("published_by","publishedBy"),Map.entry("published_at","publishedAt")),
                Set.of("scope","template","history.scope","history.template"));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(FIELDS.model);}

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("print.template", "", "打印模板", "Print templates", List.of()),
                new DataResource("print.template.version", "print.template", "打印模板版本", "Print template versions", List.of())), Map.of());
        return new Descriptor("PrintTemplate", "打印模板", "Print Template", "print", 2, Category.CONFIGURATION, List.of(), List.of(
                operation("PrintTemplate", "list", "打印模板：查看列表", "View templates", "print.template:read",
                        new PageOperation("print/index", "/print/management", "打印模板：查看列表", "View templates", "GET", "/api/printing/templates")),
                operation("PrintTemplate", "read", "打印模板：查看", "View template", "print.template:read",
                        new PageOperation("print/index", "/print/management", "打印模板：查看", "View template", "GET", "/api/printing/templates/{id}")),
                operation("PrintTemplate", "create", "打印模板：新增", "Create template", "print.template:design",
                        new PageOperation("print/index", "/print/management", "打印模板：新增", "Create template", "POST", "/api/printing/templates")),
                operation("PrintTemplate", "update", "打印模板：修改", "Save template", "print.template:design",
                        new PageOperation("print/index", "/print/management", "打印模板：修改", "Save template", "PUT", "/api/printing/templates/{id}")),
                operation("PrintTemplate", "publish", "打印模板：发布", "Publish template", "print.template:publish",
                        new PageOperation("print/index", "/print/management", "打印模板：发布", "Publish template", "POST", "/api/printing/templates/{id}/publish")),
                operation("PrintTemplate", "versions", "打印模板：查看版本", "View template versions", "print.template:read",
                        new PageOperation("print/index", "/print/management", "打印模板：查看版本", "View template versions", "GET", "/api/printing/templates/{id}/versions")),
                operation("PrintTemplate", "restore", "打印模板：恢复历史版本", "Restore template version", "print.template:design",
                        new PageOperation("print/index", "/print/management", "打印模板：恢复历史版本", "Restore template version", "POST", "/api/printing/templates/{id}/restore"))), access);
    }
}
