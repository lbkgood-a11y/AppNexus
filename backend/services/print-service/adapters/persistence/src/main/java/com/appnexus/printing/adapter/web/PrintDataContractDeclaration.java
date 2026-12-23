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

/** 打印数据契约专用及公共入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class PrintDataContractDeclaration implements com.appnexus.contracts.businessobject.ObjectCommandProvider {
    private static final ObjectFieldModel MODEL=model();

    /** 契约有租户定义、内置样例和业务能力三种来源；原始定义 JSON 不作为返回字段。 */
    private static ObjectFieldModel model(){
        Map<String,ObjectFieldModel.Field> fields=new java.util.LinkedHashMap<>();
        fields.put("recordId",new ObjectFieldModel.Field("LONG","print_data_contract.id，数据库自增主键"));
        fields.put("tenantId",new ObjectFieldModel.Field("UUID","print_data_contract.tenant_id，可信租户"));
        fields.put("code",new ObjectFieldModel.Field("TEXT","print_data_contract.code，租户输入或内置设计与业务能力的契约编码"));
        fields.put("definition",new ObjectFieldModel.Field("JSON","print_data_contract.definition_json，经打印领域规则清洗后固化"));
        for(String who:List.of("created","updated")){
            fields.put(who+"By",new ObjectFieldModel.Field("UUID","print_data_contract."+who+"_by，可信审计账号"));
            fields.put(who+"At",new ObjectFieldModel.Field("TIMESTAMP","print_data_contract."+who+"_at，数据库 UTC 时间"));
        }
        var writable=new java.util.HashSet<>(Set.of("code","nameZh","nameEn"));
        for(String name:List.of("nameZh","nameEn"))fields.put(name,new ObjectFieldModel.Field("TEXT",
                "print_data_contract.definition_json."+name+"，或由 PrintDesignCatalog 和业务对象提供"));
        for(String path:List.of("fields.","fields.columns.")){
            for(String key:List.of("key","labelZh","labelEn","sample")){
                fields.put(path+key,new ObjectFieldModel.Field("TEXT","print_data_contract.definition_json."+path+key+"，或由内置设计与业务能力投影生成"));
                writable.add(path+key);
            }
        }
        var readable=new java.util.HashSet<>(writable);
        fields.put("designOnly",new ObjectFieldModel.Field("BOOLEAN","PrintDesignCatalog 内置设计标识，租户和业务契约为 false"));
        fields.put("purpose",new ObjectFieldModel.Field("TEXT","打印能力提供方给出的 PRINT 用途"));
        fields.put("version",new ObjectFieldModel.Field("LONG","业务对象 Capability.dataVersion"));
        for(String key:List.of("type","required","unit"))fields.put("fields."+key,new ObjectFieldModel.Field(
                key.equals("required")?"BOOLEAN":"TEXT","业务对象 Capability.fields 的 "+key+"，配置入口无权指定"));
        readable.addAll(Set.of("designOnly","version","purpose","fields.type","fields.required","fields.unit"));
        return new ObjectFieldModel(fields,Map.of("list",new ObjectFieldModel.Access(readable,Set.of()),
                "create",new ObjectFieldModel.Access(readable,writable)));
    }

    @Override public java.util.Optional<ObjectFieldModel> fieldModel(){return java.util.Optional.of(MODEL);}
    static void requireInput(String operation, Map<?,?> input) {
        if(!MODEL.operations().get(operation).accepts(input,""))throw new IllegalArgumentException("打印字段超出操作声明");
    }
    static List<Map<String,Object>> result(String operation,List<Map<String,Object>> values){
        return values.stream().map(row->MODEL.operations().get(operation).project(row,"")).toList();
    }
    private final ObjectProvider<PrintDataContractCommandRuntime> commands;

    /** @param commands 延迟取得原配置用例的类型化命令端口 */
    public PrintDataContractDeclaration(ObjectProvider<PrintDataContractCommandRuntime> commands){this.commands=commands;}
    @Override public Set<String> commandOperations(){return Set.of("list","create");}
    @Override public BusinessObjectCommandRuntime commandRuntime(){return commands.getIfAvailable();}
    @Override public Set<String> commandPermissions(Operation operation){
        return "list".equals(operation.operationCode())?PrintSceneManagement.CONTRACT_READ_PERMISSIONS:Set.of(operation.permissionCode());
    }

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("print.datacontract", "", "打印数据契约", "Print data contracts", List.of())), Map.of());
        return new Descriptor("PrintDataContract", "打印数据契约", "Print Data Contract", "print", 2, Category.CONFIGURATION, List.of(), List.of(
                operation("PrintDataContract", "list", "打印数据契约：查看列表", "View data contracts", "print.template:design",
                        new PageOperation("print/index", "/print/management", "打印数据契约：查看列表", "View data contracts", "GET", "/api/printing/design-contracts")),
                operation("PrintDataContract", "create", "打印数据契约：新增", "Create data contract", "print.template:design",
                        new PageOperation("print/index", "/print/management", "打印数据契约：新增", "Create data contract", "POST", "/api/printing/design-contracts"))), access);
    }
}
