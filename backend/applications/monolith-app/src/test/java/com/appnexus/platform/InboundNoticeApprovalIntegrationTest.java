package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.appnexus.contracts.businessobject.BusinessObjects.Binding;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.PageRelationship;
import com.appnexus.contracts.workflow.WorkflowContext;
import com.appnexus.platform.businessobject.BusinessObjectManagement;
import com.appnexus.platform.authorization.RoleManagement;
import com.appnexus.platform.authorization.RolePermissionManagement;
import com.appnexus.platform.authorization.SubjectRoleManagement;
import com.appnexus.platform.authorization.DataScopeAuthorization;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import com.appnexus.workflow.application.WorkflowRuntime;
import com.appnexus.workflow.core.WorkflowModel;
import com.appnexus.workflow.core.WorkflowModel.*;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 使用真实会话、统一数据授权、Flowable 和仓储事务验证无主数据身份的入仓审批。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties={"app.workflow.engine.enabled=true","app.workflow.worker.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class InboundNoticeApprovalIntegrationTest extends WorkflowDatabaseTestSupport {
  private static final String TYPE="BulkInboundReceipt";
  private static final String CAPABILITY="inboundNoticeApproval";
  private static final String SUBMIT="/api/bulk-inbound-receipts:issue";
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mvc;
  @Autowired MyBatisPlatformAdministration administration;
  @Autowired BusinessObjectManagement bindings;
  @Autowired WorkflowRuntime workflow;
  @Autowired RoleManagement roles;
  @Autowired RolePermissionManagement permissions;
  @Autowired SubjectRoleManagement subjects;
  @org.springframework.boot.test.web.server.LocalServerPort int browserBackendPort;

  /** 拒绝无配置、未指派、停用及跨租户账号；交付批准后才签发，驳回后不签发。 */
  @Test void tenantUserApprovesAndTrustedDeliveryIssuesNotice() throws Exception {
    administration.initializeAdministrator("admin-test");
    UUID admin=UUID.fromString(jdbc.queryForObject(
        "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));
    UUID owner=account(), reviewer=account(), outsider=account();
    UUID tenant=administration.createTenant(admin,UUID.randomUUID(),"入仓审批测试租户",owner).id();
    UUID foreign=administration.createTenant(admin,UUID.randomUUID(),"入仓审批外租户",outsider).id();
    administration.addMember(admin,tenant,reviewer);
    Cookie applicantSession=session(owner,tenant);
    Cookie reviewerSession=session(reviewer,tenant);
    Cookie outsiderSession=session(outsider,foreign);
    String t=tenant.toString(), warehouse=id(), partner=id(), product=id();
    jdbc.update("INSERT INTO md_warehouse(id,tenant_id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'AP-W','审批仓')",warehouse,t);
    jdbc.update("INSERT INTO md_partner(id,tenant_id,code,name,partner_type) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'AP-OWNER','审批货主','CUSTOMER')",partner,t);
    String unit=id();
    jdbc.update("INSERT INTO md_product_unit_group(tenant_id,code,name) VALUES(UUID_TO_BIN(?),'AP-MASS','审批质量单位组')",t);
    jdbc.update("INSERT INTO md_product_unit(id,tenant_id,code,name,dimension_code) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'AP-KG','审批千克','AP-MASS')",unit,t);
    jdbc.update("""
        INSERT INTO md_product_v1(id,tenant_id,code,name,status,product_form,specification_mode,structure_state,base_unit_id)
        VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'AP-P','审批商品','ENABLED','PHYSICAL','NONE','COMPLETE',UUID_TO_BIN(?))
        """,product,t,unit);
    String notice=id(), rejected=id();
    String payload=notice(notice,"AP-IN-001",warehouse,partner,product,unit);
    submit(applicantSession,payload,409);
    assertThat(count(t,notice)).isZero();
    configure(admin,owner,tenant,reviewer);
    submit(reviewerSession,payload,403);
    submit(outsiderSession,payload,403);
    assertThat(count(t,notice)).isZero();
    submit(applicantSession,payload,204);
    assertThat(state(t,notice)).isEqualTo("DRAFT:SUBMITTED");
    submit(applicantSession,payload,409);
    assertThat(count(t,notice)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM wf_instance WHERE tenant_id=? AND object_id=?",Integer.class,t,notice))
        .isEqualTo(1);
    assertThat(issued(t,notice)).isFalse();
    mvc.perform(post("/api/bulk-inbound-notices/{id}/tasks",notice).cookie(applicantSession).with(csrf())
        .contentType("application/json").content("{\"requestId\":\""+id()+"\",\"identity\":\"OTHER\"}"))
        .andExpect(status().isConflict());

    String task=task(t,notice);
    String instance=jdbc.queryForObject("SELECT instance_id FROM wf_task WHERE tenant_id=? AND id=?",String.class,t,task);
    mvc.perform(get("/api/workflow/instances/{id}",instance).cookie(applicantSession))
        .andExpect(status().isOk()).andExpect(jsonPath("$.document.route").value("/warehousing/inbound-notices"))
        .andExpect(jsonPath("$.instance.object_id").value(notice))
        .andExpect(jsonPath("$.approvalSummary.title").value("入仓审批 " + notice))
        .andExpect(jsonPath("$.approvalSummary.markdown").value(true))
        .andExpect(jsonPath("$.approvalSummary.description").value(org.hamcrest.Matchers.containsString("| # |")))
        .andExpect(jsonPath("$.approvalSummary.description").value(org.hamcrest.Matchers.containsString("| 1 | 12 | AH&#45;01 |")));
    mvc.perform(get("/api/workflow/instances/{id}",instance).cookie(reviewerSession))
        .andExpect(status().isOk()).andExpect(jsonPath("$.document.route").doesNotExist());
    mvc.perform(get("/api/workflow/instances/{id}",instance).cookie(outsiderSession))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/workflow/tasks/{id}",task).cookie(reviewerSession))
        .andExpect(status().isOk()).andExpect(jsonPath("$.document.route").doesNotExist())
        .andExpect(jsonPath("$.approvalSummary.description").value(TYPE + " 审批"));
    mvc.perform(get("/api/bulk-warehouse-documents/INBOUND_NOTICE/{id}",notice).cookie(reviewerSession))
        .andExpect(status().isForbidden());
    grantDocumentEntry(admin,tenant,reviewer,false);
    Cookie restrictedReader=session(reviewer,tenant);
    mvc.perform(get("/api/workflow/tasks/{id}",task).cookie(restrictedReader))
        .andExpect(status().isOk()).andExpect(jsonPath("$.document.route").value("/warehousing/inbound-notices"))
        .andExpect(jsonPath("$.approvalSummary.description").value(TYPE + " 审批"));
    mvc.perform(get("/api/bulk-warehouse-documents/INBOUND_NOTICE/{id}",notice).cookie(restrictedReader))
        .andExpect(status().isForbidden());
    grantDocumentEntry(admin,tenant,reviewer,true);
    Cookie readerSession=session(reviewer,tenant);
    mvc.perform(get("/api/workflow/tasks/{id}",task).cookie(readerSession))
        .andExpect(status().isOk()).andExpect(jsonPath("$.document.route").value("/warehousing/inbound-notices"))
        .andExpect(jsonPath("$.instance.object_id").value(notice))
        .andExpect(jsonPath("$.approvalSummary.markdown").value(true))
        .andExpect(jsonPath("$.approvalSummary.description").value(org.hamcrest.Matchers.containsString("| # |")))
        .andExpect(jsonPath("$.approvalSummary.description").value(org.hamcrest.Matchers.containsString("| 1 | 12 | AH&#45;01 |")));
    mvc.perform(get("/api/bulk-warehouse-documents/INBOUND_NOTICE/{id}",notice).cookie(readerSession))
        .andExpect(status().isOk()).andExpect(jsonPath("$.header.documentNo").value("AP-IN-001"))
        .andExpect(jsonPath("$.lines.length()").value(1));
    mvc.perform(get("/api/workflow/tasks/{id}",task).cookie(outsiderSession))
        .andExpect(status().isNotFound());
    checkBrowser(readerSession,applicantSession,notice);
    assertThat(jdbc.queryForObject("SELECT actor FROM wf_task WHERE tenant_id=? AND id=?",String.class,t,task))
        .isEqualTo(reviewer.toString());
    assertThat(jdbc.queryForObject("SELECT organization_id FROM wf_instance WHERE tenant_id=? AND object_id=?",String.class,t,notice)).isEmpty();
    action(applicantSession,task,"APPROVE",409);
    action(outsiderSession,task,"APPROVE",404);
    jdbc.update("UPDATE tenant_member SET enabled=FALSE WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",t,reviewer.toString());
    mvc.perform(post("/api/workflow/tasks/{id}/actions",task).cookie(reviewerSession).with(csrf())
        .header("Idempotency-Key",id()).contentType("application/json").content("{\"action\":\"APPROVE\"}"))
        .andExpect(status().is4xxClientError());
    assertThat(issued(t,notice)).isFalse();
    jdbc.update("UPDATE tenant_member SET enabled=TRUE WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",t,reviewer.toString());

    action(session(reviewer,tenant),task,"APPROVE",200);
    awaitDelivered(t,notice,"ISSUED:APPROVED");
    assertThat(issued(t,notice)).isTrue();
    var issueTime=issueTime(t,notice);
    assertThat(jdbc.update("""
        UPDATE wf_job j JOIN wf_instance w ON w.tenant_id=j.tenant_id AND w.id=j.instance_id
        SET j.state='READY',j.due_at=CURRENT_TIMESTAMP(6)
        WHERE w.tenant_id=? AND w.object_id=? AND j.kind='TERMINAL' AND j.state='DONE'
        """,t,notice)).isEqualTo(1);
    awaitDelivered(t,notice,"ISSUED:APPROVED");
    assertThat(issueTime(t,notice)).isEqualTo(issueTime);
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/bulk-inbound-notices/{id}",notice)
        .cookie(applicantSession).with(csrf()).contentType("application/json")
        .content("{\"version\":0,\"notice\":"+payload+"}"))
        .andExpect(status().isConflict());

    submit(applicantSession,notice(rejected,"AP-IN-002",warehouse,partner,product,unit),204);
    action(session(reviewer,tenant),task(t,rejected),"REJECT",200);
    awaitDelivered(t,rejected,"CANCELLED:REJECTED");
    assertThat(issued(t,rejected)).isFalse();
  }

  /** 可选真实浏览器验收，使用隔离容器和当前短期会话。 */
  private void checkBrowser(Cookie session,Cookie applicant,String notice) throws Exception {
    var script=System.getProperty("inbound.approval.browser.script");
    if(script==null) return;
    var log=java.nio.file.Files.createTempFile("inbound-approval-browser-", ".log");
    var browser=new ProcessBuilder("python",script).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    try(var input=new java.io.PrintWriter(browser.getOutputStream(),false,java.nio.charset.StandardCharsets.UTF_8)){
      input.println(browserBackendPort);
      input.println(session.getValue());
      input.println(notice);
      input.println(applicant.getValue());
    }
    try {
      assertThat(browser.waitFor(3,java.util.concurrent.TimeUnit.MINUTES)).as("浏览器日志 %s",log).isTrue();
      assertThat(browser.exitValue()).as("浏览器日志 %s",log).isZero();
    } finally {
      if(browser.isAlive()) browser.destroyForcibly();
    }
  }

  /** 通过统一授权授予原单权限；可刻意缺少商品读取范围以复验引用限制。 */
  private void grantDocumentEntry(UUID admin,UUID tenant,UUID reviewer,boolean includeProduct) {
    var context=new RoleManagement.Context(admin,tenant,null);
    var role=roles.create(context,new RoleManagement.Create(includeProduct ? "inbound_approval_reader" : "inbound_approval_partial_reader","审批原单读取",null,100));
    var permissionIds=new java.util.HashSet<UUID>();
    var policies=new java.util.HashSet<RolePermissionManagement.DataPolicy>();
    for(String resource:List.of(com.appnexus.bulkwarehousing.api.WarehouseBalances.RESOURCE,
        "masterdata.warehouse","masterdata.partner","masterdata.product")){
      if (!includeProduct && "masterdata.product".equals(resource)) continue;
      var permission=UUID.fromString(jdbc.queryForObject(
          "SELECT BIN_TO_UUID(id) FROM access_permission WHERE code=?",String.class,resource+":read"));
      permissionIds.add(permission);
      policies.add(new RolePermissionManagement.DataPolicy(permission,DataScopeAuthorization.ScopeType.ALL,resource,Set.of()));
    }
    permissions.replaceAuthorization(context,role.id(),role.version(),permissionIds,policies,"验证原单入口");
    var member=UUID.fromString(jdbc.queryForObject(
        "SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
        String.class,tenant.toString(),reviewer.toString()));
    var assigned=subjects.memberRoles(context,member);
    var updated=new java.util.HashSet<>(assigned.roleIds());
    updated.add(role.id());
    subjects.replaceMemberRoles(context,member,assigned.authorityVersion(),updated,"验证审批穿透");
  }

  private void configure(UUID admin,UUID owner,UUID tenant,UUID reviewer) {
    String t=tenant.toString(), definition=id();
    var platform=new Context(t,admin.toString(),id());
    var tenantAdmin=new Context(t,owner.toString(),id());
    bindings.savePageRelationships(platform,TYPE,-1,List.of(new PageRelationship("issue",TYPE+".issue")));
    bindings.activate(platform,TYPE,0,true);
    bindings.grant(platform,TYPE,t,true);
    var model=new WorkflowModel("入仓审批",TYPE,"approval",Mode.APPROVAL,CAPABILITY,List.of(),
        List.of(node("start",Kind.START,List.of()),node("review",Kind.REVIEW,List.of(new Person("MEMBER",reviewer.toString()))),
            node("end",Kind.END,List.of())),
        List.of(new Edge("start","review",null,null,false),new Edge("review","end",null,null,false)),
        Map.of("APPROVED",CAPABILITY,"REJECTED",CAPABILITY), List.of(), null,
        new WorkflowModel.ApprovalSummary("入仓审批 {{objectId}}", "{{objectType}} 审批 {{noticeNo}} {{expectedArrivalAt}} {{plannedQuantities}} {{contractNos}} {{remark}}\n\n{{lineDetails}}",true));
    var bypass=new WorkflowModel("缺少人工审批",TYPE,"approval",Mode.APPROVAL,CAPABILITY,List.of(),
        List.of(node("start",Kind.START,List.of()),node("end",Kind.END,List.of())),
        List.of(new Edge("start","end",null,null,false)),Map.of("APPROVED",CAPABILITY,"REJECTED",CAPABILITY));
    assertThat(workflow.validate(new WorkflowContext(t,owner.toString(),id()),bypass)).isNotEmpty();
    workflow.save(new WorkflowContext(t,owner.toString(),id()),definition,-1,model);
    workflow.publish(new WorkflowContext(t,owner.toString(),id()),definition,0);
    bindings.save(tenantAdmin,TYPE,-1,List.of(new Binding(id(),"入仓通知审批",definition,1,List.of(),"issue","WORKFLOW",TYPE+".issue",null)));
    bindings.publish(tenantAdmin,TYPE,0);
  }

  private static Node node(String id,Kind kind,List<Person> people) {
    return new Node(id,id,kind,people,Completion.ALL,false,null,Set.of(),Map.of(),2,3600,null,true);
  }

  private UUID account() {
    UUID account=UUID.randomUUID();
    jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'入仓审批测试账号','unused')",
        account.toString(),"inbound-approval-"+account);
    return account;
  }

  private Cookie session(UUID account,UUID tenant) throws Exception {
    return mvc.perform(post("/bff/tenants/current").with(authenticated(account.toString(),0)).with(csrf())
        .contentType("application/json").content("{\"tenantId\":\""+tenant+"\"}"))
        .andExpect(status().isOk()).andReturn().getResponse().getCookie("JSESSIONID");
  }

  private static String notice(String id,String number,String warehouse,String partner,String product,String unit) {
    return """
        {"id":"%s","noticeNo":"%s","warehouseId":"%s","ownerPartnerId":"%s",
         "expectedArrivalAt":"2031-05-10T08:00:00Z","remark":"摘要样本",
         "lines":[{"id":"%s","item":{"productId":"%s","identityId":"%s","kind":"PRODUCT","productVersion":0},
                   "baseUnitId":"%s","limit":20,"plannedQuantity":12,"contractNo":"AH-01"}]}
        """.formatted(id,number,warehouse,partner,id(),product,product,unit);
  }

  private void submit(Cookie session,String payload,int expected) throws Exception {
    mvc.perform(post(SUBMIT).cookie(session).with(csrf()).contentType("application/json").content(payload))
        .andExpect(status().is(expected));
  }

  private void action(Cookie session,String task,String action,int expected) throws Exception {
    mvc.perform(post("/api/workflow/tasks/{id}/actions",task).cookie(session).with(csrf()).header("Idempotency-Key",id())
        .contentType("application/json").content("{\"action\":\""+action+"\",\"values\":{}}"))
        .andExpect(status().is(expected));
  }

  /** 定时扫描器需独立消费队列；测试不能调用手动 dispatch 代替自动签发。 */
  private void awaitDelivered(String tenant,String notice,String expected) throws InterruptedException {
    for(int attempts=0;attempts<100;attempts++){
      if(expected.equals(state(tenant,notice))&&Boolean.TRUE.equals(jdbc.queryForObject("""
          SELECT EXISTS (SELECT 1 FROM wf_job j JOIN wf_instance w ON w.tenant_id=j.tenant_id AND w.id=j.instance_id
          WHERE w.tenant_id=? AND w.object_id=? AND j.kind='TERMINAL' AND j.state='DONE')
          """,Boolean.class,tenant,notice)))return;
      Thread.sleep(100);
    }
    assertThat(state(tenant,notice)).as("终态交付状态").isEqualTo(expected);
    throw new AssertionError("终态作业未完成");
  }

  private String task(String tenant,String notice) {
    return jdbc.queryForObject("""
        SELECT t.id FROM wf_task t JOIN wf_instance i ON i.tenant_id=t.tenant_id AND i.id=t.instance_id
        WHERE i.tenant_id=? AND i.object_id=? AND t.state='OPEN'
        """,String.class,tenant,notice);
  }

  private String state(String tenant,String notice) {
    return jdbc.queryForObject("SELECT CONCAT(status,':',approval_state) FROM bw_inbound_notice WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",String.class,tenant,notice);
  }

  private java.sql.Timestamp issueTime(String tenant,String notice) {
    return jdbc.queryForObject("SELECT issued_at FROM bw_inbound_notice WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",
        java.sql.Timestamp.class,tenant,notice);
  }

  private boolean issued(String tenant,String notice) {
    return Boolean.TRUE.equals(jdbc.queryForObject("SELECT issued_at IS NOT NULL FROM bw_inbound_notice WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",Boolean.class,tenant,notice));
  }

  private int count(String tenant,String notice) {
    return jdbc.queryForObject("SELECT COUNT(*) FROM bw_inbound_notice WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",Integer.class,tenant,notice);
  }

  private static String id(){return UUID.randomUUID().toString();}
}
