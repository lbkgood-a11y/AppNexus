package com.appnexus.printing.adapter.web;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import java.util.Map;
import java.util.Set;
import com.appnexus.contracts.businessobject.BusinessObjectCommandRuntime;
import com.appnexus.printing.api.PrintSceneManagement;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** 打印场景专用及公共入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class PrintSceneDeclaration implements com.appnexus.contracts.businessobject.ObjectCommandProvider {
    private static final ObjectFieldModel MODEL=model();
    private static ObjectFieldModel model(){
        var write=Set.of("code","name","contract","templateId","copies","enabled","revision");
        var read=new java.util.HashSet<>(write);read.add("id");
        var list=new java.util.HashSet<>(read);
        list.addAll(Set.of("audit.createdBy","audit.createdAt","audit.updatedBy","audit.updatedAt","audit.createdByName","audit.updatedByName"));
        return new ObjectFieldModel(Map.ofEntries(
                field("audit.createdByName","TEXT","created_by","授权解析创建账号显示名称"),
                field("audit.updatedByName","TEXT","updated_by","授权解析修改账号显示名称"),
                field("tenantId","UUID","tenant_id","可信租户"),
                field("id","UUID","id","服务端生成"),
                field("code","TEXT","code","创建时指定，更新时复核不可变编码"),
                field("name","TEXT","name","场景维护输入"),
                field("contract","TEXT","data_contract","受控打印数据契约；响应名 data_contract"),
                field("templateId","UUID","template_id","已发布模板；响应名 template_id"),
                field("copies","INTEGER","copies","业务输入，缺省打印份数"),
                field("enabled","BOOLEAN","enabled","场景启用状态"),
                field("revision","LONG","revision","当前修订号，更新时并发校验"),
                field("audit.createdBy","UUID","created_by","可信创建账号"),
                field("audit.updatedBy","UUID","updated_by","可信修改账号"),
                field("audit.createdAt","TIMESTAMP","created_at","数据库 UTC 时间"),
                field("audit.updatedAt","TIMESTAMP","updated_at","数据库 UTC 时间")),
                Map.of("list",new ObjectFieldModel.Access(list,Set.of()),"create",new ObjectFieldModel.Access(read,write),
                        "update",new ObjectFieldModel.Access(read,write)));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String column,String origin){
        return Map.entry(key,new ObjectFieldModel.Field(type,"print_scene."+column+"，"+origin));
    }
    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static void requireInput(String operation,Map<?,?> input){
        if(!MODEL.operations().get(operation).accepts(input,""))throw new IllegalArgumentException("打印场景字段越界");
    }
    /** 保留已发布响应的下划线名称，在唯一逻辑字段上检查操作上限。 */
    static List<Map<String,Object>> result(String operation,List<Map<String,Object>> rows){
        var readable=MODEL.operations().get(operation).readable();
        return rows.stream().map(row->{
            Map<String,Object> values=new java.util.LinkedHashMap<>();
            row.forEach((key,value)->{
                String field=switch(key){case "data_contract" -> "contract";case "template_id" -> "templateId";default -> key;};
                if(readable.contains(field))values.put(key,value);
            });
            return values;
        }).toList();
    }

    private final ObjectProvider<PrintSceneCommandRuntime> commands;

    /** @param commands 延迟取得原配置用例的类型化命令端口 */
    public PrintSceneDeclaration(ObjectProvider<PrintSceneCommandRuntime> commands){this.commands=commands;}
    @Override public Set<String> commandOperations(){return Set.of("list","create","update");}
    @Override public BusinessObjectCommandRuntime commandRuntime(){return commands.getIfAvailable();}
    @Override public Set<String> commandPermissions(Operation operation){
        return "list".equals(operation.operationCode())?PrintSceneManagement.SCENE_READ_PERMISSIONS:Set.of(operation.permissionCode());
    }

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("print.scene", "", "打印场景", "Print scenes", List.of())), Map.of());
        return new Descriptor("PrintScene", "打印场景", "Print Scene", "print", 2, Category.CONFIGURATION, List.of(), List.of(
                operation("PrintScene", "list", "打印场景：查看列表", "View scenes", "print.job:submit",
                        new PageOperation("print/index", "/print/management", "打印场景：查看列表", "View scenes", "GET", "/api/printing/scenes")),
                operation("PrintScene", "create", "打印场景：新增", "Create scene", "print.template:publish",
                        new PageOperation("print/index", "/print/management", "打印场景：新增", "Create scene", "POST", "/api/printing/scenes")),
                operation("PrintScene", "update", "打印场景：修改", "Save scene", "print.template:publish",
                        new PageOperation("print/index", "/print/management", "打印场景：修改", "Save scene", "PUT", "/api/printing/scenes/{id}"))), access);
    }
}
