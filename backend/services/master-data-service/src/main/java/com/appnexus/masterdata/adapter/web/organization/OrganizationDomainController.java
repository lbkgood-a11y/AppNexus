package com.appnexus.masterdata.adapter.web.organization;
import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.ResponseReferenceNames;
import com.appnexus.contracts.operation.ResponseReferenceNames.Binding;
import com.appnexus.masterdata.organization.OrganizationStructure; import java.time.Instant; import java.util.*;
import org.springframework.http.*; import org.springframework.web.bind.annotation.*;
/** 组织领域 HTTP 入口；权限由权限中心能力校验，组织域只维护结构和任职约束。 */
@RestController @EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS) @RequestMapping("/api/organization/domain") public class OrganizationDomainController {
 private final OrganizationStructure domain; public OrganizationDomainController(OrganizationStructure domain){this.domain=domain;}
 public record TypeInput(String code,String name,Boolean enabled,Long version) {} public record UnitInput(String code,UUID typeId,UUID parentId,String name,Boolean enabled,Long version,String localCurrency) {}
 private final OrganizationStructure domain; private final com.appnexus.platform.authorization.FieldProtection protection; private final tools.jackson.databind.json.JsonMapper json;
 /** @param domain 组织业务用例 @param protection 平台字段保护 @param json 应用请求与响应映射器 */
 public OrganizationDomainController(OrganizationStructure domain,com.appnexus.platform.authorization.FieldProtection protection,tools.jackson.databind.json.JsonMapper json){this.domain=domain;this.protection=protection;this.json=json;}
 public record TypeInput(String code,String name,Boolean enabled,Long version) {} public record UnitInput(String code,UUID typeId,UUID parentId,String name,Boolean enabled,Long version) {}
 public record MoveInput(UUID parentId,long version) {} public record RelationInput(String relationType,UUID sourceId,UUID targetId) {} public record PositionInput(UUID organizationId,String code,String name,Boolean enabled,Long version) {}
 public record AssignmentInput(UUID personId,UUID positionId,Instant startsAt,Instant endsAt,Boolean enabled,Long version) {} public record LeaderInput(UUID organizationId,UUID assignmentId,boolean selected) {}
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="OrganizationType.list", reference=true, enforceDeclaredPermission=true)
 @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_organization_type")
 @GetMapping("/types") List<?> types(){return domain.types().stream().map(row -> OrganizationFieldModels.TYPE.result("list",row,json)).toList();} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationType.create", reference=true, enforceDeclaredPermission=true)
 @PostMapping("/types") ResponseEntity<?> createType(@RequestBody Map<String,Object> body){
     var i=OrganizationFieldModels.TYPE.input("create",body,json,TypeInput.class);
     var row=domain.createType(code(i.code()),name(i.name()));
     return ResponseEntity.status(201).body(OrganizationFieldModels.TYPE.result("create",row,json));
 } @com.appnexus.contracts.operation.OperationBinding(id="OrganizationType.update", reference=true, enforceDeclaredPermission=true)
 @PutMapping("/types/{id}") Object updateType(@PathVariable UUID id,@RequestBody Map<String,Object> body){
     var i=OrganizationFieldModels.TYPE.input("update",body,json,TypeInput.class);
     var row=domain.updateType(id,name(i.name()),required(i.enabled()),required(i.version()));
     return OrganizationFieldModels.TYPE.result("update",row,json);
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.list",reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_organization_unit")
 @ResponseReferenceNames({
     @Binding(path="",type="organization",id="parentId",name="parentName")})
 @GetMapping("/units") List<?> units(){return domain.units();} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.create",reference=true, enforceDeclaredPermission=true)
  @PostMapping("/units") ResponseEntity<?> createUnit(@RequestBody UnitInput i){return ResponseEntity.status(201).body(domain.createUnit(code(i.code()),Objects.requireNonNull(i.typeId()),i.parentId(),name(i.name()),i.localCurrency()));} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.update",reference=true, enforceDeclaredPermission=true)
  @PutMapping("/units/{id}") Object updateUnit(@PathVariable UUID id,@RequestBody UnitInput i){return domain.updateUnit(id,name(i.name()),required(i.enabled()),required(i.version()),i.localCurrency());} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.move",reference=true, enforceDeclaredPermission=true)
  @PostMapping("/units/{id}/move") Object move(@PathVariable UUID id,@RequestBody MoveInput i){return domain.moveUnit(id,i.parentId(),i.version());} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.inspectImpact",reference=true, enforceDeclaredPermission=true)
  @GetMapping("/units/{id}/impact") Object impact(@PathVariable UUID id){return domain.impact(id);}
 @GetMapping("/units") Object units(){return OrganizationUnitDeclaration.output("list",domain.units(),json);} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.create",reference=true, enforceDeclaredPermission=true)
  @PostMapping("/units") ResponseEntity<?> createUnit(@RequestBody Map<String,Object> raw){
    var i=OrganizationUnitDeclaration.bind("create",raw,UnitInput.class,json);
    return ResponseEntity.status(201).body(OrganizationUnitDeclaration.output("create",domain.createUnit(code(i.code()),Objects.requireNonNull(i.typeId()),i.parentId(),name(i.name())),json));
 } @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.update",reference=true, enforceDeclaredPermission=true)
  @PutMapping("/units/{id}") Object updateUnit(@PathVariable UUID id,@RequestBody Map<String,Object> raw){
    var i=OrganizationUnitDeclaration.bind("update",raw,UnitInput.class,json);
    return OrganizationUnitDeclaration.output("update",domain.updateUnit(id,name(i.name()),required(i.enabled()),required(i.version())),json);
 } @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.move",reference=true, enforceDeclaredPermission=true)
  @PostMapping("/units/{id}/move") Object move(@PathVariable UUID id,@RequestBody Map<String,Object> raw){
    var i=OrganizationUnitDeclaration.bind("move",raw,MoveInput.class,json);
    return OrganizationUnitDeclaration.output("move",domain.moveUnit(id,i.parentId(),i.version()),json);
 } @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.inspectImpact",reference=true, enforceDeclaredPermission=true)
  @GetMapping("/units/{id}/impact") Object impact(@PathVariable UUID id){return OrganizationUnitDeclaration.output("inspectImpact",domain.impact(id),json);}
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="OrganizationRelation.list", reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_organization_relation")
 @ResponseReferenceNames({
     @Binding(path="",type="organization",id="sourceId",name="sourceName"),
     @Binding(path="",type="organization",id="targetId",name="targetName"),
     @Binding(type="dictionary:organization_relation_type",id="relationType",name="relationTypeName",uuid=false)})
 @GetMapping("/relations") List<?> relations(){return domain.relations().stream().map(row -> OrganizationFieldModels.RELATION.result("list",row,json)).toList();} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationRelation.create", reference=true, enforceDeclaredPermission=true)
  @PostMapping("/relations") ResponseEntity<?> createRelation(@RequestBody Map<String,Object> body){
     var i=OrganizationFieldModels.RELATION.input("create",body,json,RelationInput.class);
     var row=domain.createRelation(code(i.relationType()),Objects.requireNonNull(i.sourceId()),Objects.requireNonNull(i.targetId()));
     return ResponseEntity.status(201).body(OrganizationFieldModels.RELATION.result("create",row,json));
 } @com.appnexus.contracts.operation.OperationBinding(id="OrganizationRelation.delete", reference=true, enforceDeclaredPermission=true)
  @DeleteMapping("/relations/{id}") void deleteRelation(@PathVariable UUID id,@RequestParam Map<String,String> parameters){
     // 只排除安全链声明的 CSRF 传输参数；业务字段继续检查。
     var fields=new LinkedHashMap<>(parameters);
     fields.remove("_csrf");
     if(!OrganizationFieldModels.RELATION.model.operations().get("delete").accepts(fields,"")) throw new IllegalArgumentException("关系删除只接受版本");
     domain.deleteRelation(id,Long.parseLong(parameters.get("version")));
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="Position.list", reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_organization_position")
 @ResponseReferenceNames({
     @Binding(path="",type="organization",id="organizationId",name="organizationName")})
 @GetMapping("/positions") List<?> positions(){return domain.positions().stream().map(row -> OrganizationFieldModels.POSITION.result("list",row,json)).toList();} @com.appnexus.contracts.operation.OperationBinding(id="Position.create", reference=true, enforceDeclaredPermission=true)
  @PostMapping("/positions") ResponseEntity<?> createPosition(@RequestBody Map<String,Object> body){
     var i=OrganizationFieldModels.POSITION.input("create",body,json,PositionInput.class);
     var row=domain.createPosition(Objects.requireNonNull(i.organizationId()),code(i.code()),name(i.name()));
     return ResponseEntity.status(201).body(OrganizationFieldModels.POSITION.result("create",row,json));
 } @com.appnexus.contracts.operation.OperationBinding(id="Position.update", reference=true, enforceDeclaredPermission=true)
  @PutMapping("/positions/{id}") Object updatePosition(@PathVariable UUID id,@RequestBody Map<String,Object> body){
     var i=OrganizationFieldModels.POSITION.input("update",body,json,PositionInput.class);
     var row=domain.updatePosition(id,name(i.name()),required(i.enabled()),required(i.version()));
     return OrganizationFieldModels.POSITION.result("update",row,json);
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="PositionAssignment.list", reference=true, enforceDeclaredPermission=true)
  @com.appnexus.contracts.operation.RecordAuditSource(table="tenant_person_position")
 @ResponseReferenceNames({
     @Binding(path="",type="position",id="positionId",name="positionName"),
     @Binding(type="person",id="personId",name="personName")})
 @GetMapping("/assignments") List<?> assignments(){return domain.assignments().stream().map(row -> OrganizationFieldModels.ASSIGNMENT.result("list",row,json)).toList();} @com.appnexus.contracts.operation.OperationBinding(id="PositionAssignment.create", reference=true, enforceDeclaredPermission=true)
  @PostMapping("/assignments") ResponseEntity<?> createAssignment(@RequestBody Map<String,Object> body){
     var i=OrganizationFieldModels.ASSIGNMENT.input("create",body,json,AssignmentInput.class);
     var row=domain.createAssignment(Objects.requireNonNull(i.personId()),Objects.requireNonNull(i.positionId()),Objects.requireNonNull(i.startsAt()),i.endsAt());
     return ResponseEntity.status(201).body(OrganizationFieldModels.ASSIGNMENT.result("create",row,json));
 } @com.appnexus.contracts.operation.OperationBinding(id="PositionAssignment.update", reference=true, enforceDeclaredPermission=true)
  @PutMapping("/assignments/{id}") Object updateAssignment(@PathVariable UUID id,@RequestBody Map<String,Object> body){
     var i=OrganizationFieldModels.ASSIGNMENT.input("update",body,json,AssignmentInput.class);
     var row=domain.updateAssignment(id,i.endsAt(),required(i.enabled()),required(i.version()));
     return OrganizationFieldModels.ASSIGNMENT.result("update",row,json);
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */

 @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.listLeaders", reference=true, enforceDeclaredPermission=true)
  @ResponseReferenceNames({
     @Binding(path="",type="organization",id="organizationId",name="organizationName")})
 @GetMapping("/leaders") Object leaders(){return OrganizationUnitDeclaration.output("listLeaders",domain.leaders(),json);} @com.appnexus.contracts.operation.OperationBinding(id="OrganizationUnit.setLeader", reference=true, enforceDeclaredPermission=true)
  @PutMapping("/leaders") void leader(@RequestBody Map<String,Object> raw){
    var i=OrganizationUnitDeclaration.bind("setLeader",raw,LeaderInput.class,json);
    domain.setLeader(Objects.requireNonNull(i.organizationId()),Objects.requireNonNull(i.assignmentId()),i.selected());
 }
 /** 操作契约关联下方真实接口；仅供展示与一致性校验，主体、权限及业务约束仍由原用例执行。 */
 @com.appnexus.contracts.operation.OperationBinding(id="PersonDirectory.list",reference=true, enforceDeclaredPermission=true)
  @GetMapping("/persons") List<?> persons(@RequestAttribute(name="com.appnexus.platform.tenant.VerifiedTenantContext") com.appnexus.platform.tenant.VerifiedTenantContext tenant,
          @RequestBody(required=false) Map<String,Object> input){
      return PersonDirectoryDeclaration.list(domain,protection,tenant,input==null?Set.of():input.keySet());
  }
 private String code(String value){if(value==null||!value.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,49}"))throw OrganizationHttpProblems.problem(HttpStatus.BAD_REQUEST,"INVALID_CODE","编码须为 1–50 位字母、数字、点、横线或下划线");return value;} private String name(String value){if(value==null||value.isBlank()||value.length()>100)throw OrganizationHttpProblems.problem(HttpStatus.BAD_REQUEST,"INVALID_NAME","名称须为 1–100 个字符");return value.trim();} private boolean required(Boolean value){return Objects.requireNonNull(value,"enabled");} private long required(Long value){return Objects.requireNonNull(value,"version");}
}
