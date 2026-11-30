package com.appnexus.platform;
import com.appnexus.contracts.businessobject.BusinessObjects.*;

import com.appnexus.contracts.businessobject.*;
import com.appnexus.platform.authorization.*;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

/** 真实授权中心与MySQL验证对象能力矩阵，不用允许全部的功能、范围或字段替身。 */
@SpringBootTest(properties={"app.workflow.engine.enabled=true","app.workflow.worker.enabled=false"})
@ActiveProfiles("local")
class ObjectCapabilityAuthorizationTest extends WorkflowDatabaseTestSupport {
  @Autowired BusinessObjectPlatform platform;
  @Autowired BusinessObjectExecution execution;
  @Autowired com.appnexus.contracts.workflow.WorkflowPlatform workflowPlatform;
  @Autowired MyBatisPlatformAdministration administration;
  @Autowired RoleManagement roles;
  @Autowired RolePermissionManagement permissions;
  @Autowired SubjectRoleManagement subjects;
  @Autowired MemberAuthorizationManagement members;
  @Autowired List<Provider> providers;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
  @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;

  @Test void realAuthorizationMatrixFailsClosedAndRevocationIsImmediate(){
    UUID admin=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));
    administration.initializeAdministrator("admin-test");
    UUID owner=account(admin),user=account(admin),outsider=account(admin);
    UUID tenant=administration.createTenant(admin,UUID.randomUUID(),"对象能力授权矩阵",owner).id();
    UUID other=administration.createTenant(admin,UUID.randomUUID(),"对象能力外租户",outsider).id();
    administration.addMember(admin,tenant,user);
    UUID member=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",String.class,tenant.toString(),user.toString()));
    UUID a=organization(tenant,"A"),b=organization(tenant,"B");
    var context=new Context(tenant.toString(),user.toString(),UUID.randomUUID().toString());
    var roleContext=new RoleManagement.Context(admin,tenant,null);
    var role=roles.create(roleContext,new RoleManagement.Create("matrix_"+UUID.randomUUID().toString().replace("-",""),"对象能力测试",null,100));
    var memberRoles=subjects.memberRoles(roleContext,member);
    subjects.replaceMemberRoles(roleContext,member,memberRoles.authorityVersion(),Set.of(role.id()),"矩阵角色");
    var product=providers.stream().filter(p->p.descriptor().objectType().equals("ProductApproval")).findFirst().orElseThrow().descriptor();
    var snapshot=new BusinessObjectRuntime.Snapshot(1,a.toString(),Map.of("productVersion",1));
    var otherOrganization=new BusinessObjectRuntime.Snapshot(1,b.toString(),snapshot.values());
    UUID submit=permission("masterdata.product.approval:submit");
    var ids=Set.of(submit);
    var resource="masterdata.product.approval";
    assertThat(platform.operationAllowed(context,"ProductApproval.submit",resource+":submit")).isFalse();
    assertDenied(()->platform.authorizeRecord(context,product,"submit",snapshot));
    assertThatThrownBy(()->permissions.replaceAuthorization(roleContext,role.id(),role.version(),ids,Set.of(),"缺少范围")).isInstanceOf(RuntimeException.class);
    // 固定写入历史不完整授权，复核公共准入通过后业务记录范围仍缺省拒绝。
    jdbc.update("INSERT INTO access_role_permission(role_id,permission_id,scope_type,granted_by,tenant_id) SELECT id,UUID_TO_BIN(?),'TENANT',UUID_TO_BIN(?),tenant_id FROM access_role WHERE id=UUID_TO_BIN(?)",submit.toString(),admin.toString(),role.id().toString());
    var noScope=permissions.getAuthorization(roleContext,role.id());
    assertThat(platform.operationAllowed(context,"ProductApproval.submit",resource+":submit")).isTrue();
    assertDenied(()->platform.authorizeRecord(context,product,"submit",snapshot));
    var policies=Set.of(new RolePermissionManagement.DataPolicy(submit,DataScopeAuthorization.ScopeType.ALL,resource,Set.of()));
    var granted=permissions.replaceAuthorization(roleContext,role.id(),noScope.roleVersion(),ids,policies,"开放商品审核范围");
    assertThat(platform.authorizeRecord(context,product,"submit",snapshot).values()).containsKey("productVersion");
    assertThat(platform.authorizeRecord(context,product,"submit",otherOrganization).values()).containsKey("productVersion");
    assertDenied(()->platform.authorizeRecord(new Context(other.toString(),user.toString(),UUID.randomUUID().toString()),product,"submit",snapshot));
    assertDenied(()->platform.authorizeRecord(new Context(tenant.toString(),"partner-untrusted",UUID.randomUUID().toString()),product,"submit",snapshot));
    var fieldPolicies=Set.of(new FieldSecurity.Policy(resource,"productVersion",FieldSecurity.Mode.HIDDEN));
    var restricted=permissions.replaceAuthorization(roleContext,role.id(),granted.roleVersion(),ids,policies,fieldPolicies,"字段限制");
    assertDenied(()->platform.authorizeRecord(context,product,"submit",snapshot));
    var projected=workflowPlatform.projectData(new com.appnexus.contracts.workflow.WorkflowContext(tenant.toString(),user.toString(),UUID.randomUUID().toString()),resource,Map.of("productVersion",1));
    assertThat(projected).doesNotContainKey("productVersion");
    var restored=permissions.replaceAuthorization(roleContext,role.id(),restricted.roleVersion(),ids,policies,Set.of(),"恢复字段");
    var grant=members.get(roleContext,member);
    members.replace(roleContext,member,new MemberAuthorizationManagement.Grant(role.id(),ids,Set.of(),java.time.Instant.now().minusSeconds(60),restored.roleVersion(),true),grant.authorityVersion(),"过期拒绝");
    assertDenied(()->platform.authorizeRecord(context,product,"submit",snapshot));
    var expired=members.get(roleContext,member);
    members.replace(roleContext,member,new MemberAuthorizationManagement.Grant(role.id(),ids,Set.of(),null,restored.roleVersion(),true),expired.authorityVersion(),"恢复继承");
    assertThat(platform.authorizeRecord(context,product,"submit",snapshot).values()).containsKey("productVersion");
    permissions.replaceAuthorization(roleContext,role.id(),restored.roleVersion(),Set.of(),Set.of(),"撤权立即拒绝");
    assertThat(platform.operationAllowed(context,"ProductApproval.submit",resource+":submit")).isFalse();
    assertDenied(()->platform.authorizeRecord(context,product,"submit",snapshot));
  }
  private void assertDenied(Runnable action){assertThatThrownBy(action::run).isInstanceOf(Rejection.class).hasMessage("BUSINESS_OBJECT_DATA_ACCESS_DENIED");}
  private UUID permission(String code){return UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM access_permission WHERE code=?",String.class,code));}
  private UUID account(UUID admin){UUID id=UUID.randomUUID();administration.createUser(admin,id,"matrix-"+id,"矩阵测试",encoder.encode("isolated-matrix-password"));return id;}
  private UUID organization(UUID tenant,String name){
    String type=jdbc.query("SELECT BIN_TO_UUID(id) FROM tenant_organization_type WHERE tenant_id=UUID_TO_BIN(?) AND code='BUSINESS'",r->r.next()?r.getString(1):null,tenant.toString());
    if(type==null){type=UUID.randomUUID().toString();jdbc.update("INSERT INTO tenant_organization_type(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'BUSINESS','业务组织')",tenant.toString(),type);}
    UUID id=UUID.randomUUID();jdbc.update("INSERT INTO tenant_organization_unit(tenant_id,id,code,name,type_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,UUID_TO_BIN(?))",tenant.toString(),id.toString(),id.toString(),name,type);return id;
  }
}
