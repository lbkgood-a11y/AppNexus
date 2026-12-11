package com.appnexus.platform;
import com.appnexus.masterdata.domain.personnel.PersonnelSchema;
import com.appnexus.masterdata.organization.PersonnelManagement;
import com.appnexus.masterdata.organization.PersonManagement;
import com.appnexus.masterdata.organization.PersonData;


import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.platform.persistence.organization.OrganizationAdministratorBootstrap;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;
import static com.appnexus.masterdata.organization.PersonData.*;

/** 真实 MySQL/Valkey/RBAC 验证全量人员档案、十类明细和组织用户多对多关系，隔离测试数据不进入开发库。 */
@SpringBootTest
@ActiveProfiles("local")
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
class PersonnelIntegrationTest extends DatabaseTestSupport {
  @Autowired JdbcTemplate jdbc;
  @Autowired org.springframework.test.web.servlet.MockMvc mvc;
  @Autowired PersonnelManagement personnel;
  @Autowired com.appnexus.platform.authorization.RoleManagement roles;
  @Autowired com.appnexus.platform.authorization.RolePermissionManagement permissions;
  @Autowired com.appnexus.platform.authorization.SubjectRoleManagement subjects;
  @Autowired PersonManagement master;
  @Autowired com.appnexus.masterdata.application.masterdata.StatusHistoryQuery statusHistory;
  @Autowired com.appnexus.masterdata.adapter.persistence.personnel.PersonRecordMapper personRecords;
  @Autowired OrganizationAdministratorBootstrap bootstrap;
  @Autowired com.appnexus.masterdata.organization.PersonnelExecution execution;
  @Autowired com.appnexus.contracts.workflow.WorkflowPlatform workflowPlatform;
  /** 测试主体包含可信成员及同租户组织、岗位；所有账号为独立测试账号，不使用管理员真实凭据。 */
  record Fixture(VerifiedTenantContext admin,VerifiedTenantContext user,String org,String position){}
  private Fixture fixture(){
    UUID tenant=UUID.randomUUID(),account=UUID.randomUUID(),member=UUID.randomUUID(),userAccount=UUID.randomUUID(),userMember=UUID.randomUUID(),type=UUID.randomUUID(),org=UUID.randomUUID(),position=UUID.randomUUID();
    jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'人员测试租户')",tenant.toString());
    DictionaryFixtures.seed(jdbc,tenant,null);
    for(var pair:List.of(Map.entry(account,member),Map.entry(userAccount,userMember))){
      jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'人员测试用户','unused')",pair.getKey().toString(),"person-"+pair.getKey());
      jdbc.update("INSERT INTO tenant_member(id,tenant_id,account_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",pair.getValue().toString(),tenant.toString(),pair.getKey().toString());
    }
    jdbc.update("INSERT INTO tenant_organization_type(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'BUSINESS','业务组织')",tenant.toString(),type.toString());
    jdbc.update("INSERT INTO tenant_organization_unit(tenant_id,id,code,type_id,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'ORG1',UUID_TO_BIN(?),'人员业务组织')",tenant.toString(),org.toString(),type.toString());
    jdbc.update("INSERT INTO tenant_organization_position(tenant_id,id,organization_id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),'POS1','人员业务岗位')",tenant.toString(),position.toString(),org.toString());
    bootstrap.initialize(tenant,member);
    return new Fixture(new VerifiedTenantContext(account,tenant,member,1),new VerifiedTenantContext(userAccount,tenant,userMember,1),org.toString(),position.toString());
  }
  private String person(Fixture f,String code){return master.create(f.admin(),Kind.PERSON,new Input(code,"测试业务人员",Map.of("birthDate","2000-01-01","employmentStatus","ACTIVE","identityNumber","TEST-DOCUMENT"),0)).get("id");}
  private long version(Fixture f,String id){return personnel.read(f.admin(),id).person().version();}
  /** 主档 Mapper 即使绕过用例直接调用，也不能执行未携带计划的读或未获许可的写。 */
  @Test void personnelMapperRequiresCrudPlanAndWritePermit(){
    var f=fixture();var c=f.admin();String id=person(f,"GUARDED");
    var unplanned=new com.appnexus.platform.authorization.RowAccessControl.Predicate("",List.of());
    assertThatThrownBy(()->personRecords.count(c.tenantId().toString(),"",null,unplanned))
        .hasRootCauseMessage("SCOPED_SQL_PLAN_REQUIRED");
    assertThatThrownBy(()->personRecords.status(c.tenantId().toString(),id,false,0))
        .hasRootCauseMessage("SCOPED_WRITE_PLAN_REQUIRED");
    assertThat(personnel.read(c,id).person().enabled()).isTrue();
    assertThat(version(f,id)).isZero();
  }

  /** 仅显式授权的档案可读写；请求中的人员身份不能替代记录授权。 */
  @Test void personnelQueryFollowsOnlyExplicitRecordGrant(){
    var f=fixture();var c=f.admin();var u=f.user();
    String first=person(f,"CURRENT-A"),second=person(f,"CURRENT-B");
    var context=new com.appnexus.platform.authorization.RoleManagement.Context(c.accountId(),c.tenantId(),c.memberId());
    var role=roles.create(context,new com.appnexus.platform.authorization.RoleManagement.Create("person_record_grant","指定人员档案验收",null,80));
    var permissionIds=new HashSet<UUID>();
    for(String action:List.of("read","update","set_status","detail_create","detail_update","detail_delete","assign")){
      permissionIds.add(UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM access_permission WHERE code=?",
          String.class,"masterdata.person:"+action)));
    }
    // 先保留操作权限，但仅管理员匹配该规则，验证测试成员缺少可读写的记录授权。
    var otherMemberOnly=new com.appnexus.platform.authorization.DataGrantRules.Rule(
        com.appnexus.platform.authorization.DataGrantRules.SubjectType.MEMBER,Set.of(c.memberId()),
        Set.of(UUID.fromString(first)),List.of(),false);
    var grant=permissions.replaceAuthorization(context,role.id(),role.version(),permissionIds,
        personnelPolicies(permissionIds,otherMemberOnly),"验证无适用人员记录授权");
    var assigned=subjects.memberRoles(context,u.memberId());
    subjects.replaceMemberRoles(context,u.memberId(),assigned.authorityVersion(),Set.of(role.id()),"绑定测试角色");
    assertThat(master.list(u,Kind.PERSON,"",null,1,20).total()).isZero();
    assertThatThrownBy(()->personnel.read(u,first)).hasMessage("PERSON_NOT_FOUND");
    assertThatThrownBy(()->master.setStatus(u,Kind.PERSON,first,new Status(false,0))).hasMessage("MASTER_DATA_DENIED");
    for(var pair:List.of(Map.entry(first,second),Map.entry(second,first))){
      // 逐次替换同一角色的显式记录授权，核对授权切换即撤销前一条记录。
      var recordOnly=new com.appnexus.platform.authorization.DataGrantRules.Rule(
          com.appnexus.platform.authorization.DataGrantRules.SubjectType.ROLE_MEMBERS,Set.of(),
          Set.of(UUID.fromString(pair.getKey())),List.of(),false);
      grant=permissions.replaceAuthorization(context,role.id(),grant.roleVersion(),permissionIds,
          personnelPolicies(permissionIds,recordOnly),"授权单个人员档案");
      var differentPerson=new VerifiedTenantContext(u.accountId(),u.tenantId(),u.memberId(),u.version(),
          UUID.fromString(pair.getValue()),UUID.fromString(f.org()));
      assertThat(master.list(differentPerson,Kind.PERSON,"",null,1,20).rows())
          .extracting(Row::id).containsExactly(pair.getKey());
      var selected=new VerifiedTenantContext(u.accountId(),u.tenantId(),u.memberId(),u.version(),
          UUID.fromString(pair.getKey()),UUID.fromString(f.org()));
      var page=master.list(selected,Kind.PERSON,"",null,1,20);
      assertThat(page.total()).isEqualTo(1);
      assertThat(page.rows()).extracting(Row::id).containsExactly(pair.getKey());
      assertThat(personnel.read(selected,pair.getKey()).person().id()).isEqualTo(pair.getKey());
      assertThatThrownBy(()->personnel.read(selected,pair.getValue())).hasMessage("PERSON_NOT_FOUND");
      var original=personnel.read(c,pair.getKey()).person();
      var other=personnel.read(c,pair.getValue()).person();
      assertThatThrownBy(()->master.update(selected,Kind.PERSON,pair.getValue(),
          new Input(other.code(),other.name(),other.attributes(),other.version()))).hasMessage("MASTER_DATA_DENIED");
      assertThatThrownBy(()->master.setStatus(selected,Kind.PERSON,pair.getValue(),new Status(false,other.version())))
          .hasMessage("MASTER_DATA_DENIED");
      master.update(selected,Kind.PERSON,pair.getKey(),new Input(original.code(),original.name(),original.attributes(),original.version()));
      var contact=Map.of("contactType","PHONE","contactValue","13800138000");
      var detail=new com.appnexus.masterdata.organization.PersonnelData.DetailInput(original.version()+1,contact);
      assertThatThrownBy(()->personnel.saveDetail(selected,pair.getValue(),"contacts",null,
          new com.appnexus.masterdata.organization.PersonnelData.DetailInput(other.version(),contact))).hasMessage("MASTER_DATA_DENIED");
      assertThatThrownBy(()->personnel.assign(selected,pair.getValue(),null,
          new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(c.memberId().toString(),other.version())))
          .hasMessage("MASTER_DATA_DENIED");
      String detailId=personnel.saveDetail(selected,pair.getKey(),"contacts",null,detail).get("id");
      personnel.saveDetail(selected,pair.getKey(),"contacts",detailId,
          new com.appnexus.masterdata.organization.PersonnelData.DetailInput(original.version()+2,contact));
      personnel.deleteDetail(selected,pair.getKey(),"contacts",detailId,original.version()+3);
      String assignment=personnel.assign(selected,pair.getKey(),null,
          new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(c.memberId().toString(),original.version()+4)).get("id");
      personnel.unassign(selected,pair.getKey(),assignment,original.version()+5);
      master.setStatus(selected,Kind.PERSON,pair.getKey(),new Status(false,original.version()+6));
      assertThat(personnel.read(c,pair.getKey()).person().enabled()).isFalse();
      var history=statusHistory.list(selected,com.appnexus.masterdata.api.masterdata.StatusHistory.Subject.PERSON,pair.getKey(),1,20);
      assertThat(history.total()).isEqualTo(1);
      assertThat(history.rows()).singleElement().satisfies(change->{
        assertThat(change.beforeEnabled()).isTrue();
        assertThat(change.afterEnabled()).isFalse();
        assertThat(change.createdBy()).isEqualTo(selected.accountId().toString());
      });
      assertThatThrownBy(()->statusHistory.list(selected,com.appnexus.masterdata.api.masterdata.StatusHistory.Subject.PERSON,pair.getValue(),1,20))
          .hasMessage("MASTER_DATA_DENIED");
      master.setStatus(c,Kind.PERSON,pair.getKey(),new Status(true,original.version()+7));
    }
  }
  /** 按现行 RULES 协议为每个既有人员操作设置同一条指定记录规则。 */
  private Set<com.appnexus.platform.authorization.RolePermissionManagement.DataPolicy> personnelPolicies(
      Set<UUID> permissions,com.appnexus.platform.authorization.DataGrantRules.Rule rule){
    var policies=new HashSet<com.appnexus.platform.authorization.RolePermissionManagement.DataPolicy>();
    for(UUID permission:permissions){
      policies.add(new com.appnexus.platform.authorization.RolePermissionManagement.DataPolicy(permission,
          com.appnexus.platform.authorization.DataScopeAuthorization.ScopeType.RULES,"masterdata.person",Set.of(),List.of(rule)));
    }
    return policies;
  }

  /** 校验同一角色策略同时作用于列表、详情、表单预加载和不可绕过的写入路径。 */
  @Test void fieldPoliciesProtectPersonnelProfileAndDetail() {
    var f=fixture();var c=f.admin();
    String id=master.create(c,Kind.PERSON,new Input("FIELD-PERSON","测试人员",
        Map.of("phone","13800138000","identityNumber","TEST-DOCUMENT"),0)).get("id");
    String detail=personnel.saveDetail(c,id,"contacts",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(
        0,Map.of("contactType","PHONE","contactValue","13900139000"))).get("id");
    assertThat(personnel.read(c,id).person().attributes()).containsEntry("identityNumber","TEST-DOCUMENT");
    for(var item:List.of(List.of("masterdata.person","identityNumber","HIDDEN"),
        List.of("masterdata.person","phone","MASKED"),List.of("masterdata.person.detail","contactValue","HIDDEN"))){
      assertThat(jdbc.update("INSERT INTO access_role_field_security(role_id,resource_type,field_code,display_mode,tenant_id) "+
          "SELECT role_id,?,?,?,tenant_id FROM access_member_role WHERE tenant_id=UUID_TO_BIN(?) AND member_id=UUID_TO_BIN(?)",
          item.get(0),item.get(1),item.get(2),c.tenantId().toString(),c.memberId().toString())).isPositive();
    }
    assertThat(master.fieldRestrictions(c)).containsKey("phone");
    assertThatThrownBy(()->master.fieldRestrictions(f.user())).hasMessage("MASTER_DATA_DENIED");
    var result=personnel.read(c,id);
    assertThat(result.person().attributes()).doesNotContainKey("identityNumber");
    assertThat(result.person().attributes().get("phone")).isNotEqualTo("13800138000");
    assertThat(result.details()).anySatisfy(row->assertThat(row.values()).doesNotContainKey("contactValue"));
    assertThat(master.list(c,Kind.PERSON,"FIELD-PERSON",null,1,20).rows().getFirst().attributes().get("phone"))
        .isNotEqualTo("13800138000");
    long version=result.person().version();
    assertThatThrownBy(()->master.update(c,Kind.PERSON,id,new Input("FIELD-PERSON","改名",Map.of("identityNumber","TEST-DOCUMENT"),version)))
        .hasMessage("DATA_FIELD_WRITE_DENIED");
    assertThatThrownBy(()->personnel.deleteDetail(c,id,"contacts",detail,version)).hasMessage("DATA_FIELD_WRITE_DENIED");
    assertThat(personnel.read(c,id).person().version()).isEqualTo(version);
    personnel.saveDetail(c,id,"contacts",detail,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(
        version,Map.of("contactType","PHONE","remarks","只修改备注")));
    assertThat(jdbc.queryForObject("SELECT identity_number FROM md_person WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",
         String.class,c.tenantId().toString(),id)).isEqualTo("TEST-DOCUMENT");
  }
  /** 真实 Valkey Cookie 会话驱动安全过滤链，验证详情/目录映射、no-store、普通成员拒绝和 CSRF。 */
  @Test void httpRequestsKeepRealSessionTenantAndCsrfBoundaries() throws Exception {
    var f=fixture();String id=person(f,"HTTP-PERSON");
    var selected=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/bff/tenants/current").with(authenticated(f.admin().accountId().toString(),0)).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()).contentType("application/json").content("{\"tenantId\":\""+f.admin().tenantId()+"\"}" )).andReturn().getResponse();
    assertThat(selected.getStatus()).isEqualTo(200);var cookie=selected.getCookie("JSESSIONID");
    var declaration=new com.appnexus.masterdata.adapter.web.organization.PersonDeclaration();
    var fields=declaration.fieldModel().orElseThrow();
    assertThat(fields.operations().keySet()).containsExactlyInAnyOrderElementsOf(declaration.descriptor().operations().stream().map(op->op.operationCode()).toList());
    for(String table:java.util.List.of("md_person","md_person_detail","md_person_account","tenant_person_organization","tenant_person_position","md_master_status_change")){
      var columns=fields.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+".")&&source.contains("，"))
              .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
      assertThat(columns).containsExactlyInAnyOrderElementsOf(jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
    }
    var version=jdbc.queryForObject("SELECT version FROM md_person WHERE id=UUID_TO_BIN(?)",Long.class,id);
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/master-data/person/"+id+"/details/contacts").cookie(cookie)
            .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()).contentType("application/json")
            .content("{\"version\":"+version+",\"values\":{\"contactValue\":\"x\",\"certificateNumber\":\"x\"}}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
    assertThat(jdbc.queryForObject("SELECT version FROM md_person WHERE id=UUID_TO_BIN(?)",Long.class,id)).isEqualTo(version);
    var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/master-data/person/"+id).cookie(cookie)).andReturn().getResponse();
    assertThat(response.getStatus()).isEqualTo(200);assertThat(response.getHeader("Cache-Control")).contains("no-store");
    var accountOptions=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/access/member-options").cookie(cookie)).andReturn().getResponse();
    assertThat(accountOptions.getStatus()).isEqualTo(200);assertThat(accountOptions.getContentAsString()).doesNotContain("organizationId","organizationName");
    var body=tools.jackson.databind.json.JsonMapper.builder().build().readTree(response.getContentAsString());
    assertThat(body.path("person").path("id").asText()).isEqualToIgnoringCase(id);
    assertThat(body.path("audit").path("createdBy").asText()).isEqualToIgnoringCase(f.admin().accountId().toString());
    var listRequest=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/master-data/person");
    var list=mvc.perform(listRequest.cookie(cookie).param("keyword","HTTP-PERSON")).andReturn().getResponse();
    assertThat(list.getStatus()).isEqualTo(200);
    var row=tools.jackson.databind.json.JsonMapper.builder().build().readTree(list.getContentAsString()).path("rows").path(0);
    assertThat(row.path("id").asText()).isEqualToIgnoringCase(id);
    assertThat(row.path("attributes").path("employmentStatus").asText()).isEqualTo("ACTIVE");
    assertThat(row.path("employmentStatusName").asText()).isNotBlank().isNotEqualTo("ACTIVE");
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/master-data/person/options").cookie(cookie)).andReturn().getResponse().getStatus()).isEqualTo(200);
    String input="{\"code\":\"HTTP-PERSON\",\"name\":\"篡改测试\",\"attributes\":{},\"version\":0}";
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/master-data/person/"+id).cookie(cookie).contentType("application/json").content(input)).andReturn().getResponse().getStatus()).isEqualTo(403);
    assertThat(personnel.read(f.admin(),id).person().name()).isEqualTo("测试业务人员");
    var ordinary=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/bff/tenants/current").with(authenticated(f.user().accountId().toString(),0)).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()).contentType("application/json").content("{\"tenantId\":\""+f.user().tenantId()+"\"}" )).andReturn().getResponse().getCookie("JSESSIONID");
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/master-data/person/"+id).cookie(ordinary)).andReturn().getResponse().getStatus()).isEqualTo(403);
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/master-data/person").cookie(ordinary)).andReturn().getResponse().getStatus()).isEqualTo(403);
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/master-data/person/"+id)).andReturn().getResponse().getStatus()).isEqualTo(401);
    String historyPath="/api/master-data/person/"+id+"/status-history";
    var historyRequest=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(historyPath);
    var history=mvc.perform(historyRequest.cookie(cookie)).andReturn().getResponse();
    assertThat(history.getStatus()).isEqualTo(200);
    assertThat(tools.jackson.databind.json.JsonMapper.builder().build().readTree(history.getContentAsString())
        .path("total").asLong()).isZero();
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(historyPath)
        .cookie(ordinary)).andReturn().getResponse().getStatus()).isEqualTo(403);
  }
  /** 组织页选择人员而非账号；任职和负责人经公开契约投影到关联账号，不修改账号本身的组织。 */
  @Test void organizationAppointmentUsesPersonAndResolvesLinkedAccounts() throws Exception {
    var f=fixture();String person=person(f,"POSITION-PERSON");
    personnel.assign(f.admin(),person,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),version(f,person)));
    var selected=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/bff/tenants/current").with(authenticated(f.admin().accountId().toString(),0)).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()).contentType("application/json").content("{\"tenantId\":\""+f.admin().tenantId()+"\"}")).andReturn().getResponse();
    var cookie=selected.getCookie("JSESSIONID");
    String input="{\"personId\":\""+person+"\",\"positionId\":\""+f.position()+"\",\"startsAt\":\"2020-01-01T00:00:00Z\"}";
    var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/organization/domain/assignments").cookie(cookie).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()).contentType("application/json").content(input)).andReturn().getResponse();
    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(201);
    var assignment=tools.jackson.databind.json.JsonMapper.builder().build().readTree(response.getContentAsString()).path("id").asText();
    assertThat(execution.resolveAccounts(f.admin().tenantId(),UUID.fromString(f.org()),"POSITION",f.position())).anyMatch(account->account.equalsIgnoreCase(f.user().accountId().toString()));
    jdbc.update("INSERT INTO tenant_person_leader(tenant_id,organization_id,assignment_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",f.admin().tenantId().toString(),f.org(),assignment);
    assertThat(execution.resolveAccounts(f.admin().tenantId(),UUID.fromString(f.org()),"LEADER","")).hasSize(1);
    assertThat(personnel.read(f.admin(),person).details()).anyMatch(d->d.section().equals("positions")&&d.id().equalsIgnoreCase(assignment));
    assertThat(personnel.canRepresent(f.user(),person,f.org())).isTrue();
    assertThat(execution.routeCandidate(f.user().tenantId(),f.user().memberId(),UUID.fromString(person),UUID.fromString(f.org()),"POSITION",f.position())).isTrue();
    var workflowContext = new com.appnexus.contracts.workflow.WorkflowContext(
        f.user().tenantId().toString(), f.user().accountId().toString(), UUID.randomUUID().toString(), person, f.org());
    assertThat(workflowPlatform.resolve(workflowContext.tenantId(), f.org(), "POSITION", f.position()))
        .containsExactly(workflowContext.actorId());
    assertThat(workflowPlatform.candidate(workflowContext, f.org(), "POSITION", f.position())).isTrue();
    String another=person(f,"OTHER-IDENTITY");personnel.assign(f.admin(),another,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),version(f,another)));
    personnel.saveDetail(f.admin(),another,"organizations",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,another),Map.of("organizationId",f.org())));
    assertThat(execution.routeCandidate(f.user().tenantId(),f.user().memberId(),UUID.fromString(another),UUID.fromString(f.org()),"POSITION",f.position())).isFalse();
    jdbc.update("UPDATE tenant_member SET enabled=FALSE WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",f.user().tenantId().toString(),f.user().memberId().toString());
    assertThat(execution.resolveAccounts(f.admin().tenantId(),UUID.fromString(f.org()),"LEADER","")).isEmpty();
    assertThat(workflowPlatform.resolve(workflowContext.tenantId(), f.org(), "LEADER", "")).isEmpty();
    assertThat(workflowPlatform.candidate(workflowContext, f.org(), "POSITION", f.position())).isFalse();
    assertThat(jdbc.queryForObject("SELECT enabled FROM tenant_person_position WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",Boolean.class,f.admin().tenantId().toString(),assignment)).isTrue();
  }
  /** 多身份必须显式选择；人员组织独立于账号关系，选择失效立即阻断业务请求。 */
  @Test void identitySelectionIsExplicitTenantScopedAndDoesNotMergePeople() throws Exception {
    var f=fixture();var other=fixture();String first=person(f,"IDENTITY-1"),second=person(f,"IDENTITY-2");
    personnel.assign(f.admin(),first,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),version(f,first)));
    personnel.assign(f.admin(),second,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),version(f,second)));
    assertThat(personnel.identities(f.user())).isEmpty();
    personnel.saveDetail(f.admin(),first,"organizations",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,first),Map.of("organizationId",f.org(),"isPrimary","true")));
    assertThat(personnel.identities(f.user())).hasSize(1);
    assertThat(personnel.canRepresent(f.user(),second,f.org())).isFalse();
    var selected=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/bff/tenants/current").with(authenticated(f.user().accountId().toString(),0)).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()).contentType("application/json").content("{\"tenantId\":\""+f.user().tenantId()+"\"}")).andReturn().getResponse();
    var cookie=selected.getCookie("JSESSIONID");
    String choice="{\"personId\":\""+first+"\",\"organizationId\":\""+f.org()+"\"}";
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/master-data/person/identity").cookie(cookie).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()).contentType("application/json").content(choice)).andReturn().getResponse().getStatus()).isEqualTo(200);
    assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/master-data/person/identity").cookie(cookie)).andReturn().getResponse().getContentAsString()).contains(first);
    assertThatThrownBy(()->personnel.verifyIdentity(f.user(),new com.appnexus.masterdata.organization.PersonnelData.IdentitySelection(first,other.org()))).hasMessage("PERSON_CONTEXT_REQUIRED");
    master.setStatus(f.admin(),Kind.PERSON,first,new Status(false,version(f,first)));
    assertThat(personnel.identities(f.user())).isEmpty();
  }
  @Test void allTenDetailSectionsHaveRealCreateUpdateDeleteAndAudit(){
    var f=fixture();String id=person(f,"PERSON-1");
    assertThat(master.list(f.admin(),Kind.PERSON,"",null,1,20).rows().getFirst().attributes()).doesNotContainKey("identityNumber");
    var original=personnel.read(f.admin(),id);assertThat(original.audit().createdBy()).isEqualToIgnoringCase(f.admin().accountId().toString());assertThat(original.audit().createdByName()).isEqualTo("人员测试用户");
    for(var section:PersonnelSchema.Section.values()){
      var values=new LinkedHashMap<String,String>();
      for(String field:section.required)values.put(field,"测试明细");
      if(section.fields.contains("organizationId"))values.put("organizationId",f.org());
      if(section.fields.contains("positionId"))values.put("positionId",f.position());
      if(section==PersonnelSchema.Section.CERTIFICATES)values.put("certificateType","VOCATIONAL_QUALIFICATION");
      if(section==PersonnelSchema.Section.CONTACTS)values.put("contactType","PHONE");
      if(section==PersonnelSchema.Section.ADDRESSES)values.put("addressType","HOME");
      if(section==PersonnelSchema.Section.REWARDSPENALTIES)values.put("recordType","REWARD");
      if(section.fields.contains("startsOn")){values.put("startsOn","2020-01-01");values.put("endsOn","2021-01-01");}
      String detail=personnel.saveDetail(f.admin(),id,section.code,null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,id),values)).get("id");
      assertThat(personnel.read(f.admin(),id).details()).anyMatch(d->d.id().equalsIgnoreCase(detail)&&d.section().equals(section.code));
      values.put("remarks","已更新");
      personnel.saveDetail(f.admin(),id,section.code,detail,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,id),values));
      assertThat(personnel.read(f.admin(),id).details().stream().filter(d->d.id().equalsIgnoreCase(detail)).findFirst().orElseThrow().values().get("remarks")).isEqualTo("已更新");
      long current=version(f,id);
      assertThatThrownBy(()->personnel.deleteDetail(f.admin(),id,section.code,detail,current-1)).hasMessage("MASTER_DATA_CHANGED");
      personnel.deleteDetail(f.admin(),id,section.code,detail,current);
    }
    assertThat(personnel.read(f.admin(),id).details()).isEmpty();
    assertThatThrownBy(()->master.update(f.admin(),Kind.PERSON,id,new Input("PERSON-1","测试",Map.of("birthDate","9999-01-01"),version(f,id)))).hasMessage("MASTER_DATA_INPUT_INVALID");
    long current=version(f,id);
    assertThatThrownBy(()->personnel.saveDetail(f.admin(),id,"contacts",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(current,Map.of("contactType","PHONE","contactValue","x","tenantId","forged")))).hasMessage("MASTER_DATA_INPUT_INVALID");
    assertThat(version(f,id)).isEqualTo(current);
    assertThatThrownBy(()->personnel.saveDetail(f.admin(),id,"training",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(current,Map.of("trainingName","测试","startsOn","2024-02-30")))).hasMessage("MASTER_DATA_INPUT_INVALID");
    assertThatThrownBy(()->personnel.saveDetail(f.admin(),id,"training",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(current,Map.of("trainingName","测试","startsOn","2024-05-01","endsOn","2024-01-01")))).hasMessage("MASTER_DATA_INPUT_INVALID");
    var other=fixture();
    assertThatThrownBy(()->personnel.read(other.admin(),id)).hasMessage("PERSON_NOT_FOUND");
    assertThatThrownBy(()->personnel.saveDetail(other.admin(),id,"contacts",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(current,Map.of("contactType","PHONE","contactValue","x")))).hasMessage("MASTER_DATA_CHANGED");
    assertThatThrownBy(()->personnel.saveDetail(f.admin(),id,"organizations",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(current,Map.of("organizationId",other.org())))).hasMessage("PERSON_ORGANIZATION_UNAVAILABLE");
    assertThat(personnel.read(f.admin(),id).audit().updatedBy()).isEqualToIgnoringCase(f.admin().accountId().toString());
  }
  /** 空开始日期保留空值，显式输入同一技术占位日期仍应原样回读。 */
  @Test void positionStartPreservesBlankAndExplicitDate() {
    var f = fixture();
    String id = person(f, "POSITION-DATE");
    var values = new LinkedHashMap<>(Map.of("organizationId", f.org(), "positionId", f.position(),
        "startsOn", "", "endsOn", ""));
    String detail = personnel.saveDetail(f.admin(), id, "positions", null,
        new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,id),values)).get("id");
    assertThat(personnel.read(f.admin(), id).details().getFirst().values().get("startsOn")).isEmpty();
    values.put("startsOn", "1970-01-02");
    personnel.saveDetail(f.admin(), id, "positions", detail,
        new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,id),values));
    assertThat(personnel.read(f.admin(), id).details().getFirst().values().get("startsOn")).isEqualTo("1970-01-02");
  }

  @Test void oneAccountRepresentsMultiplePeopleOnlyInItsValidOrganizationsAndNeverGainsBusinessPermission(){
    var f=fixture();var other=fixture();String first=person(f,"FIRST"),second=person(f,"SECOND");
    assertThat(personnel.canRepresent(f.user(),first,f.org())).isFalse();
    personnel.saveDetail(f.admin(),first,"organizations",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,first),Map.of("organizationId",f.org(),"isPrimary","true")));
    personnel.saveDetail(f.admin(),second,"organizations",null,new com.appnexus.masterdata.organization.PersonnelData.DetailInput(version(f,second),Map.of("organizationId",f.org())));
    String link=personnel.assign(f.admin(),first,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),version(f,first))).get("id");
    personnel.assign(f.admin(),first,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.admin().memberId().toString(),version(f,first)));
    assertThat(personnel.canRepresent(f.admin(),first,f.org())).isTrue();
    personnel.assign(f.admin(),second,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),version(f,second)));
    assertThat(personnel.canRepresent(f.user(),first,f.org())).isTrue();assertThat(personnel.canRepresent(f.user(),second,f.org())).isTrue();
    assertThat(personnel.read(f.admin(),first).assignments()).hasSize(2);
    assertThat(personnel.canRepresent(other.user(),first,f.org())).isFalse();
    assertThatThrownBy(()->personnel.read(f.user(),first)).hasMessage("MASTER_DATA_DENIED");
    assertThatThrownBy(()->personnel.assign(f.user(),first,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),version(f,first)))).hasMessage("MASTER_DATA_DENIED");
    long current=version(f,first);
    assertThatThrownBy(()->personnel.assign(f.admin(),first,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),current))).hasMessage("PERSON_USER_DUPLICATE");
    assertThat(version(f,first)).isEqualTo(current);
    assertThatThrownBy(()->personnel.assign(f.admin(),first,null,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(other.user().memberId().toString(),current))).hasMessage("PERSON_USER_UNAVAILABLE");
    personnel.assign(f.admin(),first,link,new com.appnexus.masterdata.organization.PersonnelData.AssignmentInput(f.user().memberId().toString(),current));
    personnel.unassign(f.admin(),first,link,version(f,first));assertThat(personnel.canRepresent(f.user(),first,f.org())).isFalse();
    jdbc.update("UPDATE tenant_member SET enabled=FALSE WHERE id=UUID_TO_BIN(?)",f.user().memberId().toString());
    assertThat(personnel.canRepresent(f.user(),second,f.org())).isFalse();
    assertThat(personnel.read(f.admin(),second).assignments().getFirst().active()).isFalse();
    jdbc.update("UPDATE tenant_member SET enabled=TRUE WHERE id=UUID_TO_BIN(?)",f.user().memberId().toString());
    master.setStatus(f.admin(),Kind.PERSON,second,new Status(false,version(f,second)));
    assertThat(personnel.canRepresent(f.user(),second,f.org())).isFalse();
  }
}
