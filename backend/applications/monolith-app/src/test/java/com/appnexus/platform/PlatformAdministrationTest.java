package com.appnexus.platform;

import com.appnexus.platform.tenant.PlatformAdministration;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/** 独立数据库验证平台身份、完整开通链路、幂等、停用及审计事务；平台不自动获得业务成员资格。 */
@SpringBootTest(properties="app.public-url=http://localhost:18080")
@ActiveProfiles("local")
@AutoConfigureMockMvc
class PlatformAdministrationTest extends DatabaseTestSupport {
 @Autowired MyBatisPlatformAdministration service;
 @Autowired JdbcTemplate jdbc;
 @Autowired PasswordEncoder encoder;
 @Autowired MockMvc mvc;
 UUID actor;
 @BeforeEach void initialize(){
  actor=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));
  service.initializeAdministrator("admin-test");
 }
 private UUID user(){UUID id=UUID.randomUUID();service.createUser(actor,id,"user-"+id,"Test User",encoder.encode("test-password-2026"));return id;}

 /** 租户 Provider 通过真实目录暴露，直接请求仍执行平台权限和写入约束。 */
 @Autowired java.util.List<com.appnexus.contracts.businessobject.BusinessObjects.Provider> fieldProviders;

 /** 实际管理域、注册端点和主表/关联表逐项对账，并验证 DTO 绑定前拒绝越界业务字段。 */
 @Test void administrativeFieldContractsMatchOwnedRecordsAndOperationBindings() throws Exception {
  var roleTables=java.util.List.of("access_role","access_role_data_policy","access_role_data_policy_organization","access_role_field_security","access_role_permission","access_role_audit","access_authorization_audit");
  var ownership=java.util.Map.of(
      "Account",java.util.List.of("identity_account","identity_account_mfa","identity_mfa_recovery","identity_password_recovery","account_security_log","access_account_role","identity_refresh_history","access_authorization_audit"),
      "TenantMember",java.util.List.of("tenant_member","access_member_permission","access_member_role","access_member_authorization","access_member_authorization_permission","access_member_authorization_organization","access_authorization_audit"),
      "PermissionCatalog",java.util.List.of("access_permission","access_permission_scope_type"),
      "AuthorizationTemplate",java.util.List.of("access_policy_template","access_authorization_audit"),
      "PlatformRole",roleTables,"TenantRole",roleTables,
      "PlatformTask",java.util.List.of("platform_outbox","platform_event_delivery","platform_event_delivery_attempt","platform_event_subscription_state","platform_event_consumption"));
  for(var object:ownership.entrySet()){
    var provider=fieldProviders.stream().filter(value->value.descriptor().objectType().equals(object.getKey())).findFirst().orElseThrow();
    var model=provider.fieldModel().orElseThrow();
    assertThat(model.operations().keySet()).containsExactlyInAnyOrderElementsOf(provider.descriptor().operations().stream().map(op->op.operationCode()).toList());
    for(String table:object.getValue()){
      var columns=model.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+".")&&source.contains("，"))
              .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
      assertThat(columns).as(object.getKey()+" / "+table).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
              "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
    }
  }
  var count=jdbc.queryForObject("SELECT COUNT(*) FROM identity_account",Integer.class);
  mvc.perform(post("/bff/platform/users").with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json")
          .content("{\"username\":\"field-test-invalid\",\"passwordHash\":\"forged\"}")).andExpect(status().isBadRequest())
          .andExpect(result->assertThat(result.getResolvedException()).hasMessageContaining("业务字段超出操作声明"));
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM identity_account",Integer.class)).isEqualTo(count);
 }
 @Test void tenantDeclarationUsesRealDirectoryAndTenantApi() throws Exception {
  var model=new com.appnexus.platform.managementapi.administration.TenantDeclaration().fieldModel().orElseThrow();
  for(String table:java.util.List.of("platform_tenant","platform_tenant_creation")){
    var fields=model.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+"."))
            .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
    assertThat(fields).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
  }
  String path="/bff/platform/tenants";
  UUID administrator=user(),ordinary=user(),request=UUID.randomUUID();
  String body="{\"requestId\":\""+request+"\",\"name\":\"Provider Tenant\",\"administratorAccountId\":\""+administrator+"\"}";
  mvc.perform(get("/bff/platform/business-objects").with(authenticated(actor.toString(),0)))
   .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.descriptor.objectType == 'Tenant')]").isNotEmpty());
  mvc.perform(get(path).with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(post(path).with(authenticated(ordinary.toString(),0)).with(csrf()).contentType("application/json").content(body))
   .andExpect(status().isForbidden());
  mvc.perform(post(path).with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json").content(body))
   .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Provider Tenant"));
  UUID id=service.tenants(actor,1,20,"Provider Tenant").items().getFirst().id();
  mvc.perform(put("/bff/platform/tenants/"+id).with(authenticated(actor.toString(),0)).with(csrf())
          .contentType("application/json").content("{\"name\":\"越界更新\",\"enabled\":false}")).andExpect(status().isBadRequest());
  assertThat(service.tenants(actor,1,20,"Provider Tenant").items().getFirst().name()).isEqualTo("Provider Tenant");
  mvc.perform(put(path+"/"+id).with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json")
          .content("{\"name\":\"Provider Tenant Renamed\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Provider Tenant Renamed"));
  mvc.perform(put(path+"/"+id+"/state").with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json")
          .content("{\"enabled\":false}")).andExpect(status().isOk());
  assertThat(service.tenants(actor,1,20,"Provider Tenant Renamed").items().getFirst().enabled()).isFalse();
 }

 /** 强制下线使旧 Cookie 版本失效，且操作者授权、CSRF、本人保护不能绕过。 */
 @Test void administratorRevocationInvalidatesOldSessionAndIsAudited() throws Exception {
  UUID target=user(),ordinary=user();
  var old=authenticated(target.toString(),0);
  mvc.perform(get("/bff/session").with(old)).andExpect(status().isOk());
  mvc.perform(post("/bff/platform/users/"+target+"/revoke-sessions").with(authenticated(actor.toString(),0))).andExpect(status().isForbidden());
  mvc.perform(post("/bff/platform/users/"+target+"/revoke-sessions").with(authenticated(ordinary.toString(),0)).with(csrf())).andExpect(status().isForbidden());
  mvc.perform(post("/bff/platform/users/"+target+"/revoke-sessions").with(authenticated(actor.toString(),0)).with(csrf())).andExpect(status().isOk());
  mvc.perform(get("/bff/session").with(old)).andExpect(status().isUnauthorized());
  assertThat(jdbc.queryForObject("SELECT version FROM identity_account WHERE id=UUID_TO_BIN(?)",Long.class,target.toString())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_administration_audit WHERE target_id=UUID_TO_BIN(?) AND action='USER_SESSIONS_REVOKED'",Integer.class,target.toString())).isEqualTo(1);
  assertThatThrownBy(()->service.revokeUserSessions(actor,actor)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void tenantCreationIsAtomicIdempotentAndDoesNotAddPlatformOperator(){
  UUID administrator=user(),request=UUID.randomUUID();
  var tenant=service.createTenant(actor,request,"Managed Tenant",administrator);
  assertThat(service.createTenant(actor,request,"Managed Tenant",administrator).id()).isEqualTo(tenant.id());
  // 真正开通执行器必须同步发布初始化事件，重复请求不能重复目录或伪造管理员为操作者。
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_subdivision WHERE tenant_id=UUID_TO_BIN(?) AND created_by=UUID_TO_BIN(?) AND updated_by=UUID_TO_BIN(?)",Integer.class,tenant.id().toString(),actor.toString(),actor.toString())).isEqualTo(8224);
  assertThat(service.members(actor,tenant.id(),1,20,"").items()).hasSize(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM organization_capability_grant WHERE tenant_id=UUID_TO_BIN(?)",Integer.class,tenant.id().toString())).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",Integer.class,tenant.id().toString(),actor.toString())).isZero();
  assertThatThrownBy(()->service.createTenant(actor,request,"Different Tenant",administrator)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void tenantCanBeRenamedAndStateWritesAreIdempotent(){
  var tenant=service.createTenant(actor,UUID.randomUUID()," Original Tenant ",user());
  assertThat(tenant.name()).isEqualTo("Original Tenant");
  var updated=service.updateTenant(actor,tenant.id()," Renamed Tenant ");
  assertThat(updated.name()).isEqualTo("Renamed Tenant");
  service.updateTenant(actor,tenant.id(),"Renamed Tenant");
  service.setTenantEnabled(actor,tenant.id(),false);
  service.setTenantEnabled(actor,tenant.id(),false);
  assertThat(service.tenants(actor,1,20,"Renamed").items().getFirst().enabled()).isFalse();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_administration_audit WHERE target_id=UUID_TO_BIN(?) AND action='TENANT_UPDATED'",Integer.class,tenant.id().toString())).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_administration_audit WHERE target_id=UUID_TO_BIN(?) AND action='TENANT_DISABLED'",Integer.class,tenant.id().toString())).isEqualTo(1);
 }
 @Test void ordinaryAccountCannotManagePlatformAndHttpRequiresCsrf() throws Exception {
  UUID ordinary=user();
  assertThatThrownBy(()->service.users(ordinary,1,20,"")).isInstanceOf(SecurityException.class);
  mvc.perform(get("/bff/platform/users").with(authenticated(ordinary.toString(),0))).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PLATFORM_DENIED"));
  mvc.perform(get("/bff/platform/tenants").with(authenticated(actor.toString(),0))).andExpect(status().isOk());
  mvc.perform(post("/bff/platform/users").with(authenticated(actor.toString(),0)).contentType("application/json").content("{}")).andExpect(status().isForbidden());
  mvc.perform(post("/bff/platform/users").with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json").content("{\"username\":\"invalid\",\"displayName\":\"Test\",\"password\":\"short\"}")).andExpect(status().isBadRequest());
 }
 @Test void accountContactsAreNormalizedUniqueAndResetVerificationWhenChanged() throws Exception {
  UUID id=UUID.randomUUID();
  var created=service.createUser(actor,id,"contact-"+id,"Contact User"," User@Example.COM "," +8613800138000 ",encoder.encode("test-password-2026"));
  assertThat(created.email()).isEqualTo("user@example.com");
  assertThat(created.phoneNumber()).isEqualTo("+8613800138000");
  assertThat(created.emailVerified()).isFalse();
  jdbc.update("UPDATE identity_account SET email_verified=TRUE,phone_verified=TRUE WHERE id=UUID_TO_BIN(?)",id.toString());
  var unchanged=service.updateUser(actor,id,"Contact Renamed","user@example.com","+8613800138000");
  assertThat(unchanged.emailVerified()).isTrue();
  assertThat(unchanged.phoneVerified()).isTrue();
  var changed=service.updateUser(actor,id,"Contact Renamed","next@example.com","+14155552671");
  assertThat(changed.emailVerified()).isFalse();
  assertThat(changed.phoneVerified()).isFalse();
  // 联系方式不参与目录筛选，避免字段受限时通过结果计数推断原值；目录按显示名验证更新结果。
  assertThat(service.users(actor,1,20,"Contact Renamed").items()).extracting(PlatformAdministration.User::id).contains(id);
  assertThatThrownBy(()->service.createUser(actor,UUID.randomUUID(),"duplicate-"+id,"Duplicate","NEXT@example.com",null,encoder.encode("test-password-2026"))).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
  mvc.perform(put("/bff/platform/users/"+id).with(authenticated(actor.toString(),0)).with(csrf()).contentType("application/json").content("{\"displayName\":\"HTTP User\",\"email\":\"http@example.com\",\"phoneNumber\":\"+442079460018\"}"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("http@example.com")).andExpect(jsonPath("$.phoneVerified").value(false));
 }
 @Test void membershipHasNoImplicitGrantsAndReenableDoesNotRestoreRevokedGrants(){
  var tenant=service.createTenant(actor,UUID.randomUUID(),"Members Tenant",user());UUID target=user();
  service.addMember(actor,tenant.id(),target);
  var member=service.members(actor,tenant.id(),1,100,"").items().stream().filter(m->m.accountId().equals(target)).findFirst().orElseThrow();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM organization_capability_grant WHERE member_id=UUID_TO_BIN(?)",Integer.class,member.memberId().toString())).isZero();
  jdbc.update("INSERT INTO organization_capability_grant(tenant_id,member_id,capability,granted_by) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'READ',UUID_TO_BIN(?))",tenant.id().toString(),member.memberId().toString(),member.memberId().toString());
  service.setMemberEnabled(actor,tenant.id(),member.memberId(),false);
  service.setMemberEnabled(actor,tenant.id(),member.memberId(),true);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM organization_capability_grant WHERE member_id=UUID_TO_BIN(?) AND revoked_at IS NULL",Integer.class,member.memberId().toString())).isZero();
  assertThatThrownBy(()->service.setMemberEnabled(actor,UUID.randomUUID(),member.memberId(),false)).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void removedMemberRejoinsWithSameIdentityAndWithoutOldAuthorization(){
  var tenant=service.createTenant(actor,UUID.randomUUID(),"Rejoin Tenant",user());UUID account=user();
  service.addMember(actor,tenant.id(),account);
  var original=service.members(actor,tenant.id(),1,100,"").items().stream().filter(m->m.accountId().equals(account)).findFirst().orElseThrow();
  String type=UUID.randomUUID().toString(),unit=UUID.randomUUID().toString(),position=UUID.randomUUID().toString(),assignment=UUID.randomUUID().toString();
  jdbc.update("INSERT INTO tenant_organization_type(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?)",tenant.id().toString(),type,"TYPE-"+type.substring(0,8),"类型");
  jdbc.update("INSERT INTO tenant_organization_unit(tenant_id,id,code,type_id,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,UUID_TO_BIN(?),?)",tenant.id().toString(),unit,"UNIT-"+unit.substring(0,8),type,"组织");
  jdbc.update("INSERT INTO tenant_organization_position(tenant_id,id,organization_id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),?,?)",tenant.id().toString(),position,unit,"POS-"+position.substring(0,8),"岗位");
  String person=UUID.randomUUID().toString();
  jdbc.update("INSERT INTO md_person(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,'共享人员')",tenant.id().toString(),person,"PERSON-"+person);
  jdbc.update("INSERT INTO md_person_account(tenant_id,id,person_id,member_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",tenant.id().toString(),UUID.randomUUID().toString(),person,original.memberId().toString());
  jdbc.update("INSERT INTO tenant_person_position(tenant_id,id,person_id,position_id,starts_at) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),CURRENT_TIMESTAMP(6))",tenant.id().toString(),assignment,person,position);
  jdbc.update("INSERT INTO tenant_person_leader(tenant_id,organization_id,assignment_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",tenant.id().toString(),unit,assignment);
  jdbc.update("INSERT INTO access_member_permission(tenant_id,member_id,permission_code,granted_by) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'organization.unit:read',UUID_TO_BIN(?))",tenant.id().toString(),original.memberId().toString(),original.memberId().toString());
  service.removeMember(actor,tenant.id(),original.memberId());
  var removed=service.members(actor,tenant.id(),1,100,"").items().stream().filter(m->m.accountId().equals(account)).findFirst().orElseThrow();
  assertThat(removed.removed()).isTrue();assertThat(removed.enabled()).isFalse();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM md_person_account WHERE tenant_id=UUID_TO_BIN(?) AND member_id=UUID_TO_BIN(?)",Integer.class,tenant.id().toString(),original.memberId().toString())).isZero();
  assertThat(jdbc.queryForObject("SELECT enabled FROM tenant_person_position WHERE id=UUID_TO_BIN(?)",Boolean.class,assignment)).isTrue();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_person_leader WHERE assignment_id=UUID_TO_BIN(?)",Integer.class,assignment)).isEqualTo(1);
  assertThatThrownBy(()->service.setMemberEnabled(actor,tenant.id(),original.memberId(),true)).isInstanceOf(IllegalArgumentException.class);
  service.addMember(actor,tenant.id(),account);
  var rejoined=service.members(actor,tenant.id(),1,100,"").items().stream().filter(m->m.accountId().equals(account)).findFirst().orElseThrow();
  assertThat(rejoined.memberId()).isEqualTo(original.memberId());assertThat(rejoined.enabled()).isTrue();assertThat(rejoined.removed()).isFalse();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM access_member_permission WHERE tenant_id=UUID_TO_BIN(?) AND member_id=UUID_TO_BIN(?)",Integer.class,tenant.id().toString(),original.memberId().toString())).isZero();
 }
 @Test void administratorAccountsAndMembershipsAreProtected(){
  UUID admin=user();var tenant=service.createTenant(actor,UUID.randomUUID(),"Protected Tenant",admin);
  var member=service.members(actor,tenant.id(),1,20,"").items().getFirst();
  assertThatThrownBy(()->service.setUserEnabled(actor,actor,false)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->service.setUserEnabled(actor,admin,false)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->service.setMemberEnabled(actor,tenant.id(),member.memberId(),false)).isInstanceOf(IllegalArgumentException.class);
  assertThatThrownBy(()->service.removeMember(actor,tenant.id(),member.memberId())).isInstanceOf(IllegalArgumentException.class);
 }
 @Test void bootstrapDoesNotRestoreRevokedPlatformAuthority(){
  jdbc.update("UPDATE platform_administrator SET enabled=FALSE WHERE account_id=UUID_TO_BIN(?)",actor.toString());
  try{service.initializeAdministrator("admin-test");assertThat(service.isAdministrator(actor)).isFalse();}
  finally{jdbc.update("UPDATE platform_administrator SET enabled=TRUE WHERE account_id=UUID_TO_BIN(?)",actor.toString());}
 }
 @Test void auditFailureRollsBackEntireTenantCreation(){
  UUID admin=user(),request=UUID.randomUUID(),testActor=user();
  jdbc.update("INSERT INTO platform_administrator(account_id) VALUES(UUID_TO_BIN(?))",testActor.toString());
  // 使用真实平台角色，确保失败发生在审计写入，不能由前置权限拒绝代替。
  jdbc.update("""
      INSERT INTO access_account_role(account_id,role_id,scope_type,assigned_by)
      SELECT UUID_TO_BIN(?),id,'PLATFORM',UUID_TO_BIN(?) FROM access_role WHERE system_key='PLATFORM_SUPER_ADMIN'
      """,testActor.toString(),actor.toString());
  jdbc.execute("ALTER TABLE platform_administration_audit ADD CONSTRAINT reject_tenant_creation CHECK(actor_account_id<>X'"+testActor.toString().replace("-","")+"')");
  try{assertThatThrownBy(()->service.createTenant(testActor,request,"Rollback Tenant",admin))
      .hasRootCauseInstanceOf(java.sql.SQLException.class).hasStackTraceContaining("reject_tenant_creation");}
  finally{jdbc.execute("ALTER TABLE platform_administration_audit DROP CHECK reject_tenant_creation");}
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_tenant_creation WHERE request_id=UUID_TO_BIN(?)",Integer.class,request.toString())).isZero();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_member WHERE account_id=UUID_TO_BIN(?)",Integer.class,admin.toString())).isZero();
  service.createTenant(testActor,request,"Rollback Tenant",admin);
 }

 /** 真实账号创建响应与平台审计精确关联，租户范围及无权限调用不能读取。 */
 @Test void platformUserCreationAuditIncludesActualResponse() throws Exception {
  UUID username=UUID.randomUUID();
  var response=mvc.perform(post("/bff/platform/users").with(authenticated(actor.toString(),0)).with(csrf())
      .contentType("application/json").content("{\"username\":\"audit-"+username+"\",\"displayName\":\"Audit target\",\"password\":\"audit-fixture-password-2026\"}"))
      .andExpect(status().isOk()).andReturn().getResponse();
  String trace=response.getHeader("X-Trace-Id");
  assertThat(trace).matches("[0-9a-f]{32}");
  String target=tools.jackson.databind.json.JsonMapper.builder().build()
      .readTree(response.getContentAsString()).get("id").asString();
  mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0)).param("traceId",trace))
      .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].traceId").value(trace))
      .andExpect(jsonPath("$.items[0].actor").value(actor.toString()))
      .andExpect(jsonPath("$.items[0].target").value(target))
      .andExpect(jsonPath("$.items[0].action").value("USER_CREATED"))
      .andExpect(jsonPath("$.items[0].outcome").value("COMMITTED"))
      .andExpect(jsonPath("$.items[0].status").value(200))
      .andExpect(jsonPath("$.items[0].responseTimeMs").isNumber());
  mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0))
      .param("traceId",trace).param("action","USER_CREATED").param("eventActor",actor.toString())
      .param("outcome","COMMITTED").param("from",java.time.Instant.now().minusSeconds(600).toString())
      .param("until",java.time.Instant.now().plusSeconds(600).toString()))
      .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
      .andExpect(jsonPath("$.items[0].traceId").value(trace));
  mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0))
      .param("traceId",trace).param("outcome","BUSINESS_FAILURE"))
      .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
      .andExpect(jsonPath("$.items").isEmpty());
  mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0))
      .param("from","2026-12-02T00:00:00Z").param("until","2026-12-01T00:00:00Z"))
      .andExpect(status().isBadRequest());
  mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0))
      .param("tenantId",UUID.randomUUID().toString()).param("traceId",trace))
      .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
  mvc.perform(get("/bff/platform/audits").with(authenticated(UUID.fromString(target).toString(),0))
      .param("traceId",trace)).andExpect(status().isForbidden());
 }
}
