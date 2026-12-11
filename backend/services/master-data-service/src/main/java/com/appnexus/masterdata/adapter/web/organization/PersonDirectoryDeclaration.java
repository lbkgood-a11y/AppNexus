package com.appnexus.masterdata.adapter.web.organization;
import com.appnexus.contracts.businessobject.BusinessObjects.*;

import com.appnexus.contracts.businessobject.*;
import com.appnexus.platform.configuration.NavigationPages;
import java.util.*;
import org.springframework.stereotype.Component;

/** 任职人员目录唯一声明；保留真实权限和接口，字段目录及响应投影共用本对象的数据权限定义。 */
@Component
public final class PersonDirectoryDeclaration implements BusinessObjects.Provider {
    /** 目录只引用人员主数据的任职候选投影，主表及履历由 Person 所有。 */
    private static final ObjectFieldModel MODEL = new ObjectFieldModel(Map.of(
            "id", new ObjectFieldModel.Field("UUID", "Person.id，PersonnelIdentityMapper.active 读取 md_person.id"),
            "displayName", new ObjectFieldModel.Field("TEXT", "Person.name，PersonnelIdentityMapper.active 读取 md_person.name")),
            Map.of("list", new ObjectFieldModel.Access(Set.of("id", "displayName"), Set.of())));

    @Override public Optional<ObjectFieldModel> fieldModel() { return Optional.of(MODEL); }

    /** 两个真实入口共用同一读写声明；姓名在输出前按可信主体的字段策略处理。 */
    static List<Map<String,Object>> list(com.appnexus.masterdata.organization.OrganizationStructure domain,
            com.appnexus.platform.authorization.FieldProtection protection,
            com.appnexus.platform.tenant.VerifiedTenantContext tenant, Set<String> submitted) {
        var access = MODEL.operations().get("list");
        if (!access.writable().containsAll(submitted)) throw new IllegalArgumentException("目录不接受写入字段");
        var subject = com.appnexus.platform.authorization.AccessAuthorization.Subject.tenant(
                tenant.accountId(), tenant.tenantId(), tenant.memberId());
        return protection.protect(subject,domain.persons()).stream().map(person -> {
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("id", person.id());
            if(person.displayName()!=null)row.put("displayName",person.displayName());
            row.keySet().retainAll(access.readable());
            return row;
        }).toList();
    }

    private java.util.function.Supplier<OrganizationCommandRuntime> commands=()->null;
    /** @param runtime 原组织用例命令端口，延迟取得以避免目录装配循环 */
    @org.springframework.beans.factory.annotation.Autowired
    public void commandRuntime(org.springframework.beans.factory.ObjectProvider<OrganizationCommandRuntime> runtime){
        commands=runtime::getIfAvailable;
    }
    @Override public Set<String> commandOperations(){return Set.of("list");}
    @Override public BusinessObjectCommandRuntime commandRuntime(){
        var runtime=commands.get();
        return runtime==null?null:runtime.directory();
    }

    @Override public Descriptor descriptor(){
        var operations=List.of(
            operation("list","任职人员：查看列表","Read organization units","organization.unit:read","GET","/api/organization/domain/persons",List.of("organization/index")));
        var access=new DataAccess("TENANT",List.of(new DataResource("organization.member","","任职人员目录","Personnel directory",List.of(new DataField("displayName","人员姓名","Person name","PERSON_NAME",Set.of("MASKED","HIDDEN"))),"com.appnexus.masterdata.organization.OrganizationStructure$Person")),Map.of());
        return new Descriptor("PersonDirectory","任职人员目录","Personnel directory","organization",1,Category.MASTER_DATA,List.of(),operations,access);
    }
    /** 页面别名保留原调用关系；仅声明已执行的直接业务能力，不隐式开放行范围或字段写入。 */
    private static Operation operation(String code,String zh,String en,String permission,String method,String path,List<String> pages){
        String id="PersonDirectory"+"."+code;
        var interaction=new InteractionContract(id,1,"PersonDirectory",code,zh,en,InteractionContract.Trigger.USER_ACTION,List.of());
        var views=pages.stream().map(key->{var page=Objects.requireNonNull(NavigationPages.find(key));return new PageOperation(key,page.path(),page.titleZh(),page.titleEn(),method,path);}).toList();
        // 同一业务操作的页面别名使用页面键区分，避免与主操作标识重复。
  return new Operation(code,zh,en,permission,id,views.getFirst(),views.stream().skip(1).map(view->new OperationAlias(id+"@"+view.pageKey(),view)).toList(),interaction);
    }
}
