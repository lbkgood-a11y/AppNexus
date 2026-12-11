package com.appnexus.masterdata.adapter.web.organization;

import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 人员管理专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
@org.springframework.beans.factory.annotation.Qualifier("masterRecordHistory")
public final class PersonDeclaration implements Provider {
    /** 人员主档、分类明细、受控任职及账号关联按真实表列和人员目录用例声明。 */
    @Override public java.util.Optional<ObjectFieldModel> fieldModel() {
        var fields=new java.util.LinkedHashMap<>(Map.ofEntries(
                field("history.tenantId","UUID","md_master_status_change.tenant_id，可信租户归属"),
                field("history.objectType","TEXT","md_master_status_change.object_type，业务对象或其子资源的固定编码"),
                field("history.objectId","UUID","md_master_status_change.object_id，发生启停的主数据记录 UUID"),
                field("history.version","LONG","md_master_status_change.to_version，成功启停后产生的记录版本"),
                field("history.beforeEnabled","BOOLEAN","md_master_status_change.before_enabled，变更前启用状态"),
                field("history.afterEnabled","BOOLEAN","md_master_status_change.after_enabled，变更后启用状态"),
                field("history.createdBy","UUID","md_master_status_change.created_by，可信创建账号，历史未知保留空值"),
                field("history.createdAt","TIMESTAMP","md_master_status_change.created_at，数据库 UTC 创建时间"),
                field("history.audit.updatedBy","UUID","md_master_status_change.updated_by，可信修改账号，历史未知保留空值"),
                field("history.audit.updatedAt","TIMESTAMP","md_master_status_change.updated_at，数据库 UTC 修改时间"),
                field("history.id","LONG","md_master_status_change.id，数据库生成的记录主键"),
                field("id","UUID","md_person.id，档案 UUID，服务端生成"),
                field("tenantId","UUID","md_person.tenant_id，可信租户归属"),
                field("code","TEXT","md_person.code，租户内同类唯一编码，创建后不可修改"),
                field("name","TEXT","md_person.name，业务名称，必填，最多 200 字符"),
                field("attributes.englishName","TEXT","md_person.english_name，英文名称，最多 500 字符，缺省空"),
                field("attributes.phone","TEXT","md_person.phone，联系电话文本，最多 500 字符，缺省空，不转换数字以保留区号"),
                field("attributes.email","TEXT","md_person.email，电子邮箱，最多 200 字符，缺省空，非空时校验邮箱格式"),
                field("enabled","BOOLEAN","md_person.enabled，缺省启用；停用仅限制未来业务使用，不删除历史资料"),
                field("version","LONG","md_person.version，乐观锁版本，缺省 0，每次修改递增 1"),
                field("attributes.gender","TEXT","md_person.gender，性别；文本最多 500 字符，缺省空"),
                field("attributes.birthDate","TEXT","md_person.birth_date，出生日期，ISO yyyy-MM-dd，缺省空，不得为未来日期；文本最多 500 字符，缺省空"),
                field("attributes.ethnicity","TEXT","md_person.ethnicity，民族；文本最多 500 字符，缺省空"),
                field("attributes.nativePlace","TEXT","md_person.native_place，籍贯；文本最多 500 字符，缺省空"),
                field("attributes.politicalStatus","TEXT","md_person.political_status，政治面貌；文本最多 500 字符，缺省空"),
                field("attributes.identityType","TEXT","md_person.identity_type，证件类型；文本最多 500 字符，缺省空"),
                field("attributes.identityNumber","TEXT","md_person.identity_number，证件号码，敏感档案字段，仅详情授权读取；文本最多 500 字符，缺省空"),
                field("attributes.workNature","TEXT","md_person.work_nature，工作性质；文本最多 500 字符，缺省空"),
                field("attributes.bloodType","TEXT","md_person.blood_type，血型；文本最多 500 字符，缺省空"),
                field("attributes.emergencyContact","TEXT","md_person.emergency_contact，紧急联系人；文本最多 500 字符，缺省空"),
                field("attributes.emergencyPhone","TEXT","md_person.emergency_phone，紧急联系电话；文本最多 500 字符，缺省空"),
                field("attributes.maritalStatus","TEXT","md_person.marital_status，婚姻状况；文本最多 500 字符，缺省空"),
                field("attributes.hobbies","TEXT","md_person.hobbies，爱好特长；文本最多 500 字符，缺省空"),
                field("attributes.skillLevel","TEXT","md_person.skill_level，工作技能等级；文本最多 500 字符，缺省空"),
                field("attributes.educationLevel","TEXT","md_person.education_level，最高学历；文本最多 500 字符，缺省空"),
                field("attributes.employmentStatus","TEXT","md_person.employment_status，人员在职状态，ACTIVE 在职、PROBATION 试用、LEAVE 离职、RETIRED 退休，存量默认 ACTIVE；文本最多 500 字符，缺省 ACTIVE"),
                field("attributes.remarks","TEXT","md_person.remarks，备注；文本最多 500 字符，缺省空"),
                field("audit.createdBy","UUID","md_person.created_by，可信创建账号，历史未知保留空值"),
                field("audit.createdAt","TIMESTAMP","md_person.created_at，数据库 UTC 创建时间"),
                field("audit.updatedBy","UUID","md_person.updated_by，可信修改账号，历史未知保留空值"),
                field("audit.updatedAt","TIMESTAMP","md_person.updated_at，数据库 UTC 修改时间"),
                field("assignment.tenantId","UUID","md_person_account.tenant_id，可信租户归属"),
                field("assignment.id","UUID","md_person_account.id，关系 UUID，服务端生成"),
                field("assignment.personId","UUID","md_person_account.person_id，同租户人员，必填"),
                field("assignment.memberId","UUID","md_person_account.member_id，同租户账号成员，必填"),
                field("assignment.audit.createdBy","UUID","md_person_account.created_by，可信创建账号，历史未知保留空值"),
                field("assignment.audit.createdAt","TIMESTAMP","md_person_account.created_at，数据库 UTC 创建时间"),
                field("assignment.audit.updatedBy","UUID","md_person_account.updated_by，可信修改账号，历史未知保留空值"),
                field("assignment.audit.updatedAt","TIMESTAMP","md_person_account.updated_at，数据库 UTC 修改时间"),
                field("detail.tenantId","UUID","md_person_detail.tenant_id，可信租户归属"),
                field("detail.id","UUID","md_person_detail.id，服务端生成明细 UUID"),
                field("detail.personId","UUID","md_person_detail.person_id，同租户人员标识，必填"),
                field("detail.section","TEXT","md_person_detail.section_code，固定十类明细编码，服务端枚举校验，无默认值"),
                field("detail.content","JSON","md_person_detail.content，该明细类型固定字段键值；最长 500 字符每项，拒绝未知键；字段见人员档案设计"),
                field("detail.audit.createdBy","UUID","md_person_detail.created_by，可信创建账号，历史未知保留空值"),
                field("detail.audit.createdAt","TIMESTAMP","md_person_detail.created_at，数据库 UTC 创建时间"),
                field("detail.audit.updatedBy","UUID","md_person_detail.updated_by，可信修改账号，历史未知保留空值"),
                field("detail.audit.updatedAt","TIMESTAMP","md_person_detail.updated_at，数据库 UTC 修改时间"),
                field("employment.tenantId","UUID","tenant_person_organization.tenant_id，可信租户归属"),
                field("employment.id","UUID","tenant_person_organization.id，归属关系 UUID"),
                field("employment.personId","UUID","tenant_person_organization.person_id，同租户人员 UUID"),
                field("employment.organizationId","UUID","tenant_person_organization.organization_id，同租户组织 UUID"),
                field("employment.isPrimary","BOOLEAN","tenant_person_organization.is_primary，是否主组织，默认 false；同人员最多一个主组织由事务约束"),
                field("employment.startsOn","DATE","tenant_person_organization.starts_on，生效业务日期，缺省无起始限制"),
                field("employment.endsOn","DATE","tenant_person_organization.ends_on，结束业务日期，缺省无限期；包含结束当天"),
                field("employment.remarks","TEXT","tenant_person_organization.remarks，归属备注，最多 500 字符，缺省空"),
                field("employment.enabled","BOOLEAN","tenant_person_organization.enabled，归属启用，默认 true"),
                field("employment.version","LONG","tenant_person_organization.version，乐观锁版本，默认 0，修改递增"),
                field("employment.audit.createdBy","UUID","tenant_person_organization.created_by，可信创建账号，历史未知保留空值"),
                field("employment.audit.createdAt","TIMESTAMP","tenant_person_organization.created_at，数据库 UTC 创建时间"),
                field("employment.audit.updatedBy","UUID","tenant_person_organization.updated_by，可信修改账号，历史未知保留空值"),
                field("employment.audit.updatedAt","TIMESTAMP","tenant_person_organization.updated_at，数据库 UTC 修改时间"),
                field("position.tenantId","UUID","tenant_person_position.tenant_id，可信租户归属"),
                field("position.id","UUID","tenant_person_position.id，任职 UUID"),
                field("position.personId","UUID","tenant_person_position.person_id，人员 UUID，不能使用租户成员 UUID"),
                field("position.positionId","UUID","tenant_person_position.position_id，组织下岗位 UUID"),
                field("position.startsAt","TIMESTAMP","tenant_person_position.starts_at，开始时间 UTC，必填"),
                field("position.endsAt","TIMESTAMP","tenant_person_position.ends_at，结束时间 UTC，缺省无限期"),
                field("position.remarks","TEXT","tenant_person_position.remarks，任职备注，最多 500 字符，缺省空"),
                field("position.enabled","BOOLEAN","tenant_person_position.enabled，默认启用"),
                field("position.version","LONG","tenant_person_position.version，乐观锁版本默认 0"),
                field("position.audit.createdBy","UUID","tenant_person_position.created_by，可信创建账号，历史未知保留空值"),
                field("position.audit.createdAt","TIMESTAMP","tenant_person_position.created_at，数据库 UTC 创建时间"),
                field("position.audit.updatedBy","UUID","tenant_person_position.updated_by，可信修改账号，历史未知保留空值"),
                field("position.audit.updatedAt","TIMESTAMP","tenant_person_position.updated_at，数据库 UTC 修改时间"),
                field("position.startUnspecified","BOOLEAN","tenant_person_position.start_unspecified，人员档案的任职开始日期未填写；默认否，含原输入不可追溯的历史记录")));
        var input=new java.util.HashSet<>(Set.of("code","name","version"));
        fields.keySet().stream().filter(key->key.startsWith("attributes.")).forEach(input::add);
        var person=new java.util.HashSet<>(input);person.addAll(Set.of("id","enabled"));
        fields.keySet().stream().filter(key->key.startsWith("audit.")).forEach(person::add);
        for(var resource:descriptor().dataAccess().resources())for(var field:resource.fields()){
            String path=(resource.resource().equals("masterdata.person")?"fieldRestrictions.":"detailFieldRestrictions.")+field.field();
            fields.put(path,new ObjectFieldModel.Field("ENUM","统一权限模型 "+resource.resource()+" 的 "+field.field()+" 模式"));
        }
        var restrictions=fields.keySet().stream().filter(key->key.startsWith("fieldRestrictions.")).collect(java.util.stream.Collectors.toSet());
        person.addAll(restrictions);
        fields.put("employmentStatusName",new ObjectFieldModel.Field("TEXT","md_person.employment_status，已授权字典名称"));
        var list=new java.util.HashSet<>(person);list.add("employmentStatusName");
        var readable=new java.util.HashSet<>(person);
        for(String key:List.of("created","updated")){
            fields.put("audit."+key+"ByName",new ObjectFieldModel.Field("TEXT","md_person."+key+"_by，租户账号名称解析"));
            readable.add("audit."+key+"ByName");
        }
        var detailInput=new java.util.HashSet<>(Set.of("version"));
        for(var section:com.appnexus.masterdata.domain.personnel.PersonnelSchema.Section.values()){
            for(String key:section.fields){
                String path="detail."+section.code+".values."+key;
                String source=switch(section.code){
                    case "organizations" -> "tenant_person_organization，经人员组织归属适配器映射 "+key;
                    case "positions" -> "tenant_person_position，经岗位目录联查及缺省日期转换映射 "+key;
                    default -> "md_person_detail.content，"+section.code+" 分类的受控 JSON 字段 "+key;};
                fields.put(path,new ObjectFieldModel.Field("TEXT",source));
                readable.add(path); detailInput.add(path);
            }
        }
        fields.put("assignment.userName",new ObjectFieldModel.Field("TEXT","md_person_account.member_id，经所属租户人员目录解析账号名称"));
        fields.put("assignment.active",new ObjectFieldModel.Field("BOOLEAN","PersonnelDirectory.catalog 返回当前有效成员，据此判断账号关联有效性"));
        readable.addAll(Set.of("detail.id","detail.section","assignment.id","assignment.memberId","assignment.userName","assignment.active"));
        fields.keySet().stream().filter(key->key.startsWith("detailFieldRestrictions.")).forEach(readable::add);
        fields.put("detail.organizationName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.organizationId 授权解析 organization"));readable.add("detail.organizationName");
        fields.put("detail.positionName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.positionId 授权解析 position"));readable.add("detail.positionName");
        fields.put("nativePlaceName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.nativePlace 授权解析 geography"));readable.add("nativePlaceName");
        fields.put("genderName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.gender 授权解析 dictionary:person_gender"));readable.add("genderName");
        fields.put("identityTypeName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.identityType 授权解析 dictionary:identity_type"));readable.add("identityTypeName");
        fields.put("workNatureName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.workNature 授权解析 dictionary:work_nature"));readable.add("workNatureName");
        fields.put("bloodTypeName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.bloodType 授权解析 dictionary:blood_type"));readable.add("bloodTypeName");
        fields.put("maritalStatusName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.maritalStatus 授权解析 dictionary:marital_status"));readable.add("maritalStatusName");
        fields.put("employmentStatusName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.employmentStatus 授权解析 dictionary:employment_status"));readable.add("employmentStatusName");
        fields.put("ethnicityName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.ethnicity 授权解析 dictionary:ethnicity"));readable.add("ethnicityName");
        fields.put("politicalStatusName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 attributes.politicalStatus 授权解析 dictionary:political_status"));readable.add("politicalStatusName");
        fields.put("detail.certificateStatusName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.certificateStatus 授权解析 dictionary:certificate_status"));readable.add("detail.certificateStatusName");
        fields.put("detail.recordTypeName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.recordType 授权解析 dictionary:reward_penalty_type"));readable.add("detail.recordTypeName");
        fields.put("detail.educationLevelName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.educationLevel 授权解析 dictionary:education_level"));readable.add("detail.educationLevelName");
        fields.put("detail.skillLevelName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.skillLevel 授权解析 dictionary:skill_level"));readable.add("detail.skillLevelName");
        fields.put("detail.certificateTypeName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.certificateType 授权解析 dictionary:certificate_type"));readable.add("detail.certificateTypeName");
        fields.put("detail.contactTypeName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.contactType 授权解析 dictionary:person_contact_type"));readable.add("detail.contactTypeName");
        fields.put("detail.addressTypeName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.addressType 授权解析 dictionary:address_type"));readable.add("detail.addressTypeName");
        fields.put("detail.degreeName",new ObjectFieldModel.Field("TEXT","ResponseReferenceNames 按 values.degree 授权解析 dictionary:academic_degree"));readable.add("detail.degreeName");
        var options=new java.util.HashSet<String>();
        for(var shape:Map.of("organizations",List.of("id","name","enabled"),"positions",List.of("id","organizationId","name","enabled"),
                "users",List.of("memberId","accountId","name"),"geography",List.of("code","name","countryCode","parentCode","enabled")).entrySet())
            for(String key:shape.getValue()){
                String path="options."+shape.getKey()+"."+key;
                fields.put(path,new ObjectFieldModel.Field(key.equals("enabled")?"BOOLEAN":"TEXT","人员用例授权后的 "+shape.getKey()+" 候选字段 "+key));options.add(path);
            }
        com.appnexus.platform.configuration.BusinessValueCatalog.PERSON.forEach((key,dictionary)->{
            for(String property:List.of("value","name","enabled")){
                String path="options.dictionaries."+key+"."+property;
                fields.put(path,new ObjectFieldModel.Field(property.equals("enabled")?"BOOLEAN":"TEXT","租户字典 "+dictionary+" 的有效选项 "+property));options.add(path);
            }
        });
        for(String key:List.of("personId","organizationId","personName","organizationName")){
            fields.put("identity."+key,new ObjectFieldModel.Field(key.endsWith("Id")?"UUID":"TEXT","PersonnelExecution.options 根据可信成员的有效人员和组织关联返回 "+key));
        }
        fields.put("history.createdByName",new ObjectFieldModel.Field("TEXT","md_master_status_change.created_by，租户审计账号名称"));
        var identity=Set.of("identity.personId","identity.organizationId");
        return java.util.Optional.of(new ObjectFieldModel(fields,Map.ofEntries(
                Map.entry("list",new ObjectFieldModel.Access(list,Set.of())),Map.entry("read",new ObjectFieldModel.Access(readable,Set.of())),
                Map.entry("fieldRestrictions",new ObjectFieldModel.Access(restrictions,Set.of())),Map.entry("options",new ObjectFieldModel.Access(options,Set.of())),
                Map.entry("create",new ObjectFieldModel.Access(Set.of("id"),input)),Map.entry("update",new ObjectFieldModel.Access(Set.of(),input)),
                Map.entry("setStatus",new ObjectFieldModel.Access(Set.of(),Set.of("version","enabled"))),
                Map.entry("createDetail",new ObjectFieldModel.Access(Set.of("detail.id"),detailInput)),Map.entry("updateDetail",new ObjectFieldModel.Access(Set.of("detail.id"),detailInput)),
                Map.entry("deleteDetail",new ObjectFieldModel.Access(Set.of(),Set.of("version"))),
                Map.entry("assign",new ObjectFieldModel.Access(Set.of("assignment.id"),Set.of("assignment.memberId","version"))),
                Map.entry("updateAssignment",new ObjectFieldModel.Access(Set.of("assignment.id"),Set.of("assignment.memberId","version"))),
                Map.entry("unassign",new ObjectFieldModel.Access(Set.of(),Set.of("version"))),
                Map.entry("myIdentities",new ObjectFieldModel.Access(Set.of("identity.personId","identity.organizationId","identity.personName","identity.organizationName"),Set.of())),
                Map.entry("currentIdentity",new ObjectFieldModel.Access(identity,Set.of())),Map.entry("selectIdentity",new ObjectFieldModel.Access(identity,identity)),
                Map.entry("readStatusHistory",new ObjectFieldModel.Access(Set.of("history.version","history.beforeEnabled","history.afterEnabled","history.createdAt","history.createdBy","history.createdByName"),Set.of())))));
    }
    private static Map.Entry<String,ObjectFieldModel.Field> field(String key,String type,String source){
        return Map.entry(key,new ObjectFieldModel.Field(type,source));
    }

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var access = new DataAccess("TENANT", List.of(
                new DataResource("masterdata.person", "", "人员档案", "Personnel", List.of(
                        field("phone","联系电话","Phone","PHONE"),field("email","邮箱","Email","EMAIL"),
                        field("identityNumber","证件号码","Identity number","IDENTIFIER"),
                        field("emergencyContact","紧急联系人","Emergency contact","PERSON_NAME"),
                        field("emergencyPhone","紧急联系电话","Emergency phone","PHONE"))),
                new DataResource("masterdata.person.detail", "masterdata.person", "人员明细", "Personnel details", List.of(
                        field("contactValue","联系方式","Contact value","TEXT"),field("address","详细地址","Address","TEXT"),
                        field("certificateNumber","证书编号","Certificate number","IDENTIFIER")))),
                Map.of("list",Set.of("ALL","RULES"),"read",Set.of("ALL","RULES"),
                    "update",Set.of("ALL","RULES"),"setStatus",Set.of("ALL","RULES"),
                    "createDetail",Set.of("ALL","RULES"),"updateDetail",Set.of("ALL","RULES"),"deleteDetail",Set.of("ALL","RULES"),
                    "assign",Set.of("ALL","RULES"),"updateAssignment",Set.of("ALL","RULES"),"unassign",Set.of("ALL","RULES")),
                List.of(new DataDimension("personId","人员档案","Personnel profile","UUID",Set.of("EQ"),"PERSON","",
                        Set.of("list","read","update","setStatus","createDetail","updateDetail","deleteDetail","assign","updateAssignment","unassign"),
                        Set.of("CURRENT_PERSON"))))
                .withStandardCrud("personId",Set.of("list","read","update","setStatus"));
        return new Descriptor("Person", "人员管理", "Personnel", "organization", 7, Category.MASTER_DATA, List.of(), List.of(
                operation("Person", "readStatusHistory", "查看人员启停历史", "Read personnel status history", "masterdata.person:read",
                        new PageOperation("organization/personnel", "/organization/personnel", "查看人员启停历史", "Read personnel status history", "GET", "/api/master-data/person/{id}/status-history")),
                operation("Person", "fieldRestrictions", "读取人员字段限制", "Read personnel field restrictions", "masterdata.person:read",
                        new PageOperation("organization/personnel", "/organization/personnel", "读取人员字段限制", "Read personnel field restrictions", "GET", "/api/master-data/person/field-restrictions")),
                operation("Person", "list", "查询人员管理", "list Personnel", "masterdata.person:read",
                        new PageOperation("organization/personnel", "/organization/personnel", "查询人员管理", "list Personnel", "GET", "/api/master-data/person")),
                operation("Person", "create", "新增人员管理", "create Personnel", "masterdata.person:create",
                        new PageOperation("organization/personnel", "/organization/personnel", "新增人员管理", "create Personnel", "POST", "/api/master-data/person")),
                operation("Person", "update", "编辑人员管理", "update Personnel", "masterdata.person:update",
                        new PageOperation("organization/personnel", "/organization/personnel", "编辑人员管理", "update Personnel", "PUT", "/api/master-data/person/{id}")),
                operation("Person", "setStatus", "启停人员管理", "setStatus Personnel", "masterdata.person:set_status",
                        new PageOperation("organization/personnel", "/organization/personnel", "启停人员管理", "setStatus Personnel", "PUT", "/api/master-data/person/{id}/status")),
                operation("Person", "read", "读取人员详情", "Read personnel profile", "masterdata.person:read",
                        new PageOperation("organization/personnel", "/organization/personnel", "读取人员详情", "Read personnel profile", "GET", "/api/master-data/person/{id}")),
                operation("Person", "options", "读取人员关联目录", "Read personnel directory", "masterdata.person:read",
                        new PageOperation("organization/personnel", "/organization/personnel", "读取人员关联目录", "Read personnel directory", "GET", "/api/master-data/person/options")),
                operation("Person", "createDetail", "新增人员明细", "Create personnel detail", "masterdata.person:detail_create",
                        new PageOperation("organization/personnel", "/organization/personnel", "新增人员明细", "Create personnel detail", "POST", "/api/master-data/person/{id}/details/{section}")),
                operation("Person", "updateDetail", "编辑人员明细", "Edit personnel detail", "masterdata.person:detail_update",
                        new PageOperation("organization/personnel", "/organization/personnel", "编辑人员明细", "Edit personnel detail", "PUT", "/api/master-data/person/{id}/details/{section}/{detailId}")),
                operation("Person", "deleteDetail", "删除人员明细", "Delete personnel detail", "masterdata.person:detail_delete",
                        new PageOperation("organization/personnel", "/organization/personnel", "删除人员明细", "Delete personnel detail", "DELETE", "/api/master-data/person/{id}/details/{section}/{detailId}")),
                operation("Person", "assign", "分配人员用户", "Assign personnel user", "masterdata.person:assign",
                        new PageOperation("organization/personnel", "/organization/personnel", "分配人员用户", "Assign personnel user", "POST", "/api/master-data/person/{id}/users")),
                operation("Person", "updateAssignment", "编辑人员用户关联", "Edit personnel user assignment", "masterdata.person:assign",
                        new PageOperation("organization/personnel", "/organization/personnel", "编辑人员用户关联", "Edit personnel user assignment", "PUT", "/api/master-data/person/{id}/users/{assignmentId}")),
                operation("Person", "unassign", "解除人员用户关联", "Remove personnel user assignment", "masterdata.person:assign",
                        new PageOperation("organization/personnel", "/organization/personnel", "解除人员用户关联", "Remove personnel user assignment", "DELETE", "/api/master-data/person/{id}/users/{assignmentId}")),
                operation("Person", "myIdentities", "查看本人人员身份", "Read own personnel identities", "",
                        new PageOperation("organization/personnel", "/organization/personnel", "查看本人人员身份", "Read own personnel identities", "GET", "/api/master-data/person/my-identities")),
                operation("Person", "currentIdentity", "查看当前人员身份", "Read current personnel identity", "",
                        new PageOperation("organization/personnel", "/organization/personnel", "查看当前人员身份", "Read current personnel identity", "GET", "/api/master-data/person/identity")),
                operation("Person", "selectIdentity", "选择本次人员身份", "Select personnel identity", "",
                        new PageOperation("organization/personnel", "/organization/personnel", "选择本次人员身份", "Select personnel identity", "POST", "/api/master-data/person/identity"))), access);
    }

    private DataField field(String field,String zh,String en,String kind) {
        return new DataField(field,zh,en,kind,Set.of("READ_ONLY","MASKED","HIDDEN"));
    }
}
