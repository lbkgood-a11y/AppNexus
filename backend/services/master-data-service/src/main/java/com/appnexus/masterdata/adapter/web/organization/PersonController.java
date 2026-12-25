package com.appnexus.masterdata.adapter.web.organization;
import java.util.Map;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import tools.jackson.databind.json.JsonMapper;
import com.appnexus.contracts.operation.ResponseReferenceNames;
import com.appnexus.contracts.operation.ResponseReferenceNames.Binding;
import com.appnexus.masterdata.organization.PersonnelManagement;
import com.appnexus.masterdata.organization.PersonManagement;
import com.appnexus.masterdata.organization.PersonData;
import com.appnexus.masterdata.organization.*;

import com.appnexus.contracts.operation.*;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.*;
import org.springframework.web.bind.annotation.*;
import static com.appnexus.masterdata.organization.PersonData.*;

/** 人员管理固定 API；复用宿主 Cookie/CSRF 链，禁止客户端指定身份。 */
@RestController
@RequestMapping("/api/master-data/person")

public final class PersonController {
  private final PersonManagement service;
  private final PersonnelManagement personnel;
  private final com.appnexus.platform.configuration.GeographyCatalog geography;
  /**
   * @param service 负责真实授权和事务的主数据服务
   * @param personnel 人员详情、十类明细和组织用户多对多关联服务
   * @param geography 地理目录公开端口；读取前复核人员权限 */
  private final ObjectFieldModel fields;
  private final JsonMapper json;
  public PersonController(PersonManagement service,PersonnelManagement personnel,com.appnexus.platform.configuration.GeographyCatalog geography,PersonDeclaration declaration,JsonMapper json){
    this.service=service;this.personnel=personnel;this.geography=geography;this.fields=declaration.fieldModel().orElseThrow();this.json=json;
  }
  /** 查询人员摘要；只从已完成字段保护的当前页批量回填在职状态名称。 */
  @OperationBinding(id="Person.list", reference=true, enforceDeclaredPermission = true)
  @ResponseReferenceNames(@Binding(path="rows",type="dictionary:employment_status",
      id="attributes.employmentStatus",name="employmentStatusName",uuid=false))
  @GetMapping("")
  public Object list(HttpServletRequest r,@RequestParam(defaultValue="") String keyword,@RequestParam(required=false) Boolean enabled,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {var result=service.list(context(r),Kind.PERSON,keyword,enabled,page,size);return Map.of("total",result.total(),"rows",result.rows().stream().map(row->project("list",row,"")).toList());}
  /** 查询当前成员人员档案的字段限制，不返回人员资料。 */
  @OperationBinding(id="Person.fieldRestrictions", reference=true, enforceDeclaredPermission = true)
  @GetMapping("/field-restrictions")
  public Object fieldRestrictions(HttpServletRequest request){return fields.operations().get("fieldRestrictions").project(service.fieldRestrictions(context(request)),"fieldRestrictions.");}
  /** 新增人员管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="Person.create", reference=true, enforceDeclaredPermission = true)
  @PostMapping("")
  public Object create(HttpServletRequest r,@RequestBody Map<String,Object> raw) {return project("create",service.create(context(r),Kind.PERSON,bind("create",raw,"",Input.class)),"");}
  /** 编辑人员管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="Person.update", reference=true, enforceDeclaredPermission = true)
  @PutMapping("/{id}")
  public void update(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> raw) {service.update(context(r),Kind.PERSON,id,bind("update",raw,"",Input.class));}
  /** 启停人员管理；真实鉴权、租户与并发校验由同一业务执行器负责。 */
  @OperationBinding(id="Person.setStatus", reference=true, enforceDeclaredPermission = true)
  @PutMapping("/{id}/status")
  public void setStatus(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> raw) {service.setStatus(context(r),Kind.PERSON,id,bind("setStatus",raw,"",Status.class));}

  /** 读取人员详情；复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.read", reference=true, enforceDeclaredPermission = true)
 @ResponseReferenceNames({
     @Binding(path="details",type="organization",id="values.organizationId",name="organizationName"),
     @Binding(path="details",type="position",id="values.positionId",name="positionName"),
     @Binding(path="person",type="geography",id="attributes.nativePlace",name="nativePlaceName",uuid=false),
     @Binding(path="person",type="geography",id="attributes.countryRegion",name="countryRegionName",uuid=false),
     @Binding(path="person",type="geography",id="attributes.province",name="provinceName",uuid=false),
     @Binding(path="person",type="geography",id="attributes.city",name="cityName",uuid=false),
     @Binding(path="person",type="dictionary:person_gender",id="attributes.gender",name="genderName",uuid=false),
     @Binding(path="person",type="dictionary:identity_type",id="attributes.identityType",name="identityTypeName",uuid=false),
     @Binding(path="person",type="dictionary:work_nature",id="attributes.workNature",name="workNatureName",uuid=false),
     @Binding(path="person",type="dictionary:blood_type",id="attributes.bloodType",name="bloodTypeName",uuid=false),
     @Binding(path="person",type="dictionary:marital_status",id="attributes.maritalStatus",name="maritalStatusName",uuid=false),
     @Binding(path="person",type="dictionary:employment_status",id="attributes.employmentStatus",name="employmentStatusName",uuid=false),
     @Binding(path="person",type="dictionary:ethnicity",id="attributes.ethnicity",name="ethnicityName",uuid=false),
     @Binding(path="person",type="dictionary:political_status",id="attributes.politicalStatus",name="politicalStatusName",uuid=false),
     @Binding(path="details",type="dictionary:certificate_status",id="values.certificateStatus",name="certificateStatusName",uuid=false),
     @Binding(path="details",type="dictionary:reward_penalty_type",id="values.recordType",name="recordTypeName",uuid=false),
     @Binding(path="details",type="dictionary:education_level",id="values.educationLevel",name="educationLevelName",uuid=false),
     @Binding(path="details",type="dictionary:skill_level",id="values.skillLevel",name="skillLevelName",uuid=false),
     @Binding(path="details",type="dictionary:certificate_type",id="values.certificateType",name="certificateTypeName",uuid=false),
     @Binding(path="details",type="dictionary:person_contact_type",id="values.contactType",name="contactTypeName",uuid=false),
     @Binding(path="details",type="dictionary:address_type",id="values.addressType",name="addressTypeName",uuid=false),
     @Binding(path="details",type="dictionary:academic_degree",id="values.degree",name="degreeName",uuid=false)})
  @GetMapping("/{id}")
  public Object read(HttpServletRequest r,@PathVariable String id){var profile=personnel.read(context(r),id);
    var access=fields.operations().get("read");
    Map<String,Object> result=new java.util.LinkedHashMap<>();
    result.put("person",project("read",profile.person(),""));
    result.put("audit",project("read",profile.audit(),"audit."));
    result.put("details",profile.details().stream().map(detail->{
        var row=project("read",detail,"detail.");
        row.put("values",access.project(detail.values(),detailPrefix(detail.section())));
        return row;
    }).toList());
    result.put("assignments",profile.assignments().stream().map(row->project("read",row,"assignment.")).toList());
    result.put("detailFieldRestrictions",access.project(profile.detailFieldRestrictions(),"detailFieldRestrictions."));
    return result;}

  /** 读取人员关联目录；geography 默认 false，true 在相同人员权限下返回本租户地理摘要。复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.options", reference=true, enforceDeclaredPermission = true)
  @GetMapping("/options")
  public Object options(HttpServletRequest r,@RequestParam(defaultValue="false") boolean geography){var c=context(r);var options=personnel.options(c);return geography?this.geography.nodes(c.tenantId()).stream().map(row->project("options",row,"options.geography.")).toList():project("options",options,"options.");}

  /** 新增人员明细；复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.createDetail", reference=true, enforceDeclaredPermission = true)
  @PostMapping("/{id}/details/{section}")
  public Object createDetail(HttpServletRequest r,@PathVariable String id,@PathVariable String section,@RequestBody Map<String,Object> raw){return project("createDetail",personnel.saveDetail(context(r),id,section,null,detailInput("createDetail",section,raw)),"detail.");}

  /** 编辑人员明细；复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.updateDetail", reference=true, enforceDeclaredPermission = true)
  @PutMapping("/{id}/details/{section}/{detailId}")
  public Object updateDetail(HttpServletRequest r,@PathVariable String id,@PathVariable String section,@PathVariable String detailId,@RequestBody Map<String,Object> raw){return project("updateDetail",personnel.saveDetail(context(r),id,section,detailId,detailInput("updateDetail",section,raw)),"detail.");}

  /** 删除人员明细；复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.deleteDetail", reference=true, enforceDeclaredPermission = true)
  @DeleteMapping("/{id}/details/{section}/{detailId}")
  public void deleteDetail(HttpServletRequest r,@PathVariable String id,@PathVariable String section,@PathVariable String detailId,@RequestParam Map<String,String> query){personnel.deleteDetail(context(r),id,section,detailId,version("deleteDetail",query));}

  /** 分配人员用户；复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.assign", reference=true, enforceDeclaredPermission = true)
  @PostMapping("/{id}/users")
  public Object assign(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> raw){return project("assign",personnel.assign(context(r),id,null,assignmentInput("assign",raw)),"assignment.");}

  /** 编辑人员用户关联；复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.updateAssignment", reference=true, enforceDeclaredPermission = true)
  @PutMapping("/{id}/users/{assignmentId}")
  public Object updateAssignment(HttpServletRequest r,@PathVariable String id,@PathVariable String assignmentId,@RequestBody Map<String,Object> raw){return project("updateAssignment",personnel.assign(context(r),id,assignmentId,assignmentInput("updateAssignment",raw)),"assignment.");}

  /** 解除人员用户关联；复用可信租户、独立权限和父档案版本，不扩大账号任职或业务权限。 */
  @OperationBinding(id="Person.unassign", reference=true, enforceDeclaredPermission = true)
  @DeleteMapping("/{id}/users/{assignmentId}")
  public void unassign(HttpServletRequest r,@PathVariable String id,@PathVariable String assignmentId,@RequestParam Map<String,String> query){personnel.unassign(context(r),id,assignmentId,version("unassign",query));}

  /** 本账号可代表的人员与组织，仅限自身关联，不需要人员管理权限。 */
  @OperationBinding(id="Person.myIdentities", reference=true, eligibility=OperationBinding.Eligibility.SELF)
  @GetMapping("/my-identities") public Object myIdentities(HttpServletRequest r){return personnel.identities(context(r)).stream().map(option->project("myIdentities",option,"identity.")).toList();}
  /** 当前会话选择仅用于展示；返回前实时复核，关联失效时返回 204 并清除旧选择。 */
  @OperationBinding(id="Person.currentIdentity", reference=true, eligibility=OperationBinding.Eligibility.SELF)
  @GetMapping("/identity") public Object currentIdentity(HttpServletRequest r){var c=context(r);var session=r.getSession(false);if(session==null||!c.tenantId().toString().equals(session.getAttribute("appnexus.personTenant")))return org.springframework.http.ResponseEntity.noContent().build();String person=(String)session.getAttribute("appnexus.person"),organization=(String)session.getAttribute("appnexus.personOrganization");if(person==null||organization==null||!personnel.canRepresent(c,person,organization)){session.removeAttribute("appnexus.person");session.removeAttribute("appnexus.personOrganization");session.removeAttribute("appnexus.personTenant");return org.springframework.http.ResponseEntity.noContent().build();}return project("currentIdentity",new com.appnexus.masterdata.organization.PersonnelData.IdentitySelection(person,organization),"identity.");}
  /** 切换请求不写浏览器身份凭据；服务端重新校验关联、人员、组织及有效期。 */
  @OperationBinding(id="Person.selectIdentity", reference=true, eligibility=OperationBinding.Eligibility.SELF)
  @PostMapping("/identity") public Object selectIdentity(HttpServletRequest r,@RequestBody Map<String,Object> raw){
    var input=bind("selectIdentity",raw,"identity.",com.appnexus.masterdata.organization.PersonnelData.IdentitySelection.class);
    var c=context(r);personnel.verifyIdentity(c,input);var session=r.getSession();session.setAttribute("appnexus.person",input.personId());session.setAttribute("appnexus.personOrganization",input.organizationId());session.setAttribute("appnexus.personTenant",c.tenantId().toString());return project("selectIdentity",input,"identity.");
  }
  /** 仅信任安全过滤器写入的上下文；响应禁止缓存含个人或合作方信息的档案。 */
  private VerifiedTenantContext context(HttpServletRequest r){
    Object value=r.getAttribute(VerifiedTenantContext.class.getName());
    if(!(value instanceof VerifiedTenantContext c))throw new Rejection(403,"MASTER_DATA_DENIED");
    return c;
  }
  private static String detailPrefix(String section){
    return "detail."+com.appnexus.masterdata.organization.PersonData.Section.parse(section).code+".values.";
  }
  private Map<String,Object> project(String operation,Object row,String prefix){
    return fields.operations().get(operation).project(json.convertValue(row,Map.class),prefix);
  }
  private <T> T bind(String operation,Map<String,Object> raw,String prefix,Class<T> type){
    if(!fields.operations().get(operation).accepts(raw,prefix))throw invalid();
    return convert(raw,type);
  }
  private <T> T convert(Map<String,Object> raw,Class<T> type){
    try{return json.convertValue(raw,type);}catch(IllegalArgumentException|tools.jackson.core.JacksonException failure){throw invalid();}
  }
  private com.appnexus.masterdata.organization.PersonnelData.DetailInput detailInput(String operation,String section,Map<String,Object> raw){
    var root=new java.util.LinkedHashMap<>(raw);
    var values=root.remove("values");var access=fields.operations().get(operation);
    if(root.keySet().stream().anyMatch(key->!key.equals("version"))||!access.accepts(root,"")
            ||!(values instanceof Map<?,?> body)||!access.accepts(body,detailPrefix(section)))throw invalid();
    return convert(raw,com.appnexus.masterdata.organization.PersonnelData.DetailInput.class);
  }
  private com.appnexus.masterdata.organization.PersonnelData.AssignmentInput assignmentInput(String operation,Map<String,Object> raw){
    var keys=new java.util.LinkedHashMap<>(raw);keys.remove("version");
    var access=fields.operations().get(operation);
    if(!access.writable().contains("version")||!access.accepts(keys,"assignment."))throw invalid();
    return convert(raw,com.appnexus.masterdata.organization.PersonnelData.AssignmentInput.class);
  }
  private long version(String operation,Map<String,String> query){
    var values=new java.util.LinkedHashMap<>(query);values.remove("_csrf");
    if(!fields.operations().get(operation).accepts(values,""))throw invalid();
    try{return Long.parseLong(values.get("version"));}catch(NumberFormatException failure){throw invalid();}
  }
  private static Rejection invalid(){return new Rejection(400,"MASTER_DATA_INPUT_INVALID");}}
