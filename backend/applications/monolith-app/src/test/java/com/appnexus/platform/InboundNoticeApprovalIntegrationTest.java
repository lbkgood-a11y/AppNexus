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
import com.appnexus.platform.authorization.FieldSecurity;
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
  @Autowired com.appnexus.platform.security.ReliableEvents preparationEvents;
  @Autowired com.appnexus.platform.security.ScheduledObjectOperations preparationOperations;
  @Autowired List<com.appnexus.contracts.data.TransactionalBusinessEvents.Consumer> preparationConsumers;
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
    verifyStudio(admin,t,product,notice,rejected,applicantSession,outsiderSession,reviewerSession,owner);
  }

  /** 真实审批终态进入跨对象登记，验证租户、配置、原单、重复请求和日志边界。 */
  private void verifyStudio(UUID admin,String tenant,String product,String notice,String rejected,
      Cookie owner,Cookie foreign,Cookie reviewer,UUID ownerId) throws Exception {
    String path="/api/business-objects/"+TYPE+"/studio", target="BulkInboundTask",template=id();
    var platform=new Context(tenant,admin.toString(),id());
    jdbc.update("""
        INSERT INTO bw_commodity_template(tenant_id,id,template_code,version,status,
          metering_strategy,quality_gate_strategy,deduction_strategy,stock_granularity,definition)
        VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'STUDIO',1,'PUBLISHED','SCALE_OR_EXTERNAL','SAMPLED','ZERO','BULK',
          JSON_OBJECT('noticeProductIds',JSON_ARRAY(?)))
        """,tenant,template,product);
    String field="""
        {"fieldKey":"ext_count","fieldType":"NUMBER","label":"补充数量","revision":-1}
        """;
    var put=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path);
    mvc.perform(put.cookie(owner).contentType("application/json").content(field)).andExpect(status().isForbidden());
    mvc.perform(get(path).cookie(foreign)).andExpect(status().isForbidden());
    mvc.perform(get(path).cookie(reviewer)).andExpect(status().isForbidden());
    studioPut(path,owner,field,200);
    studioPut(path,owner,field,409);
    studioPut(path,owner,field.replace("ext_count","noticeNo"),400);
    studioPut(path,owner,field.replace("NUMBER","SCRIPT").replace("ext_count","ext_bad"),400);
    studioPut(path,foreign,field,403);
    mvc.perform(get(path+"/"+id()).cookie(owner)).andExpect(status().is4xxClientError());
    studioPut(path,owner,"""
        {"fieldKey":"_link","fieldType":"ON","revision":-1}
        """,200);
    String attr="""
        {"fieldKey":"ext_count","value":"32","revision":-1}
        """;
    studioPut(path+"/"+notice,owner,attr.replace("32","not-a-number"),400);
    studioPut(path+"/"+notice,owner,attr,200);
    studioPut(path+"/"+notice,owner,attr,409);
    mvc.perform(get(path+"/"+notice).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.values[0].fieldValue").value("32"));
    studioPut(path+"/"+notice,owner,attr.replace("32","41").replace("-1","0"),200);
    studioPut(path+"/"+notice,owner,attr.replace("-1","0"),409);
    mvc.perform(get(path+"/"+notice).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.values[0].revision").value(1))
        .andExpect(jsonPath("$.values[0].fieldValue").value("41"))
        .andExpect(jsonPath("$.values[0].createdBy").isNotEmpty())
        .andExpect(jsonPath("$.values[0].updatedAt").isNotEmpty());
    mvc.perform(get(path+"/"+notice).cookie(foreign)).andExpect(status().isForbidden());
    String command="""
        {"revision":0,"command":{"requestId":"%s","identity":"OTHER","templateId":"%s"}}
        """.formatted(id(),template);
    mvc.perform(post(path+"/"+notice+"/runs").cookie(owner).contentType("application/json")
        .content(command)).andExpect(status().isForbidden());
    mvc.perform(post(path+"/"+notice+"/runs").cookie(foreign).with(csrf()).contentType("application/json")
        .content(command)).andExpect(status().isForbidden());
    mvc.perform(post(path+"/"+rejected+"/runs").cookie(owner).with(csrf()).contentType("application/json")
        .content(command)).andExpect(status().isConflict());
    // 仅在隔离库注入日志故障，确保成功记录与车次、模板绑定处于同一事务。
    jdbc.execute("ALTER TABLE business_object_link_run ADD CONSTRAINT ck_studio_failure CHECK (result_code <> 'SUCCESS')");
    try {
      try {
        mvc.perform(post(path+"/"+notice+"/runs").cookie(owner).with(csrf())
            .contentType("application/json").content(command)).andExpect(status().is5xxServerError());
      } catch (jakarta.servlet.ServletException error) {
        assertThat(error).hasStackTraceContaining("ck_studio_failure");
      }
      assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bw_inbound_task WHERE tenant_id=UUID_TO_BIN(?) AND notice_id=UUID_TO_BIN(?)",
          Integer.class,tenant,notice)).isZero();
      assertThat(jdbc.queryForObject("SELECT execution_template_id IS NULL FROM bw_inbound_notice WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",
          Boolean.class,tenant,notice)).isTrue();
      assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_link_run WHERE tenant_id=UUID_TO_BIN(?) AND result_code='FAILED'",
          Integer.class,tenant)).isEqualTo(1);
    } finally {
      jdbc.execute("ALTER TABLE business_object_link_run DROP CHECK ck_studio_failure");
    }
    // 两个独立请求线程使用同一业务请求键，同一车次不得重复入库。
    try(var workers=java.util.concurrent.Executors.newFixedThreadPool(2)){
      var barrier=new java.util.concurrent.CyclicBarrier(2);
      java.util.concurrent.Callable<String> submit=()->{
        barrier.await(10,java.util.concurrent.TimeUnit.SECONDS);
        return mvc.perform(post(path+"/"+notice+"/runs").cookie(owner).with(csrf())
            .contentType("application/json").content(command)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
      };
      var first=workers.submit(submit);
      var second=workers.submit(submit);
      assertThat(first.get(30,java.util.concurrent.TimeUnit.SECONDS)).isNotBlank()
          .isEqualTo(second.get(30,java.util.concurrent.TimeUnit.SECONDS));
    }
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bw_inbound_task WHERE tenant_id=UUID_TO_BIN(?) AND notice_id=UUID_TO_BIN(?)",
        Integer.class,tenant,notice)).isEqualTo(1);
    mvc.perform(get(path).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.runs.length()").value(3)).andExpect(jsonPath("$.runs[0].resultCode").value("SUCCESS"))
        .andExpect(jsonPath("$.runs[0].fieldValue").doesNotExist());
    studioPut(path,owner,"""
        {"fieldKey":"_link","fieldType":"OFF","revision":0}
        """,200);
    mvc.perform(post(path+"/"+notice+"/runs").cookie(owner).with(csrf()).contentType("application/json")
        .content(command)).andExpect(status().isConflict());
    verifyAutomaticArrival(path,notice,rejected,owner,template,tenant,command,admin,foreign);
    verifyExtensionProtection(admin,tenant,ownerId,owner,foreign,path,notice);
    bindings.grant(platform,target,tenant,false);
    mvc.perform(get(path+"/"+notice).cookie(owner)).andExpect(status().isForbidden());
  }

  /** 只有已启用、首次保存、身份完整的实际到场日期才触发；不能伪造审批、改用旧版本或重复登记。 */
  private void verifyAutomaticArrival(String path,String notice,String rejected,Cookie owner,
      String template,String tenant,String manual,UUID admin,Cookie foreign) throws Exception {
    studioPut(path,owner,"""
        {"fieldKey":"ext_arrival","fieldType":"DATE","label":"实际到场日","revision":-1}
        """,200);
    String rule="""
        {"fieldKey":"_link","fieldType":"AUTO","label":"ext_arrival","revision":1}
        """;
    studioPut(path,owner,rule.replace("ext_arrival","ext_count"),400);
    studioPut(path,owner,rule,200);
    studioPut(path,owner,rule,409);
    String request=id();
    String data="""
        {"fieldKey":"ext_arrival","value":"2025-01-01","revision":-1,"linkRevision":2,
         "arrival":{"requestId":"%s","templateId":"%s","identity":"OTHER"}}
        """.formatted(request,template);
    studioPut(path+"/"+notice,owner,data.replace("2025-01-01","2999-01-01"),400);
    studioPut(path+"/"+notice,owner,data.replace("linkRevision\":2","linkRevision\":1"),409);
    studioPut(path+"/"+rejected,owner,data,409);
    mvc.perform(get(path+"/"+rejected).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.values").isEmpty());
    mvc.perform(post(path+"/"+notice+"/runs").cookie(owner).with(csrf()).contentType("application/json")
        .content(manual.replace("revision\":0","revision\":2"))).andExpect(status().isConflict());
    // 用真实原单字段覆盖请求中的无效模板。禁止改写来源主键，失败不推进版本。
    studioPut(path,owner,"""
        {"fieldKey":"ext_tpl","fieldType":"TEXT","label":"到场模板","revision":-1}
        """,200);
    studioPut(path+"/"+notice,owner,"""
        {"fieldKey":"ext_tpl","value":"%s","revision":-1}
        """.formatted(template),200);
    String mappedRule="""
        {"revision":-1,"link":{"fieldKey":"_link","fieldType":"AUTO","revision":2,"label":"ext_arrival","mapping":{"templateId":"ext_tpl"}}}
        """;
    String releasePath=path.replace("/studio","/release");
    studioPut(releasePath,owner,mappedRule.replace("templateId","noticeId"),400);
    studioPut(releasePath,owner,mappedRule.replace("ext_tpl","ext_count"),400);
    String branches="""
        {"trigger":"arrival","revision":-1,"enabled":true,"sourceVersion":3,"branches":[
        {"slot":"quality","field":"qualityStrategy","operator":"NE","expected":"SKIP","target":"BulkInboundQualityOrder","action":"prepare",
        "targetVersion":1,"mapping":{"reference":"taskNo"},"codeSuffix":"","nameSuffix":"","stage":1,"compensate":false},
        {"slot":"receipt","field":"","operator":"ALWAYS","expected":"","target":"BulkWarehouseReceiptOrder","action":"prepare",
        "targetVersion":1,"mapping":{"reference":"taskNo"},"codeSuffix":"","nameSuffix":"","stage":1,"compensate":false},
        {"slot":"meter","field":"","operator":"ALWAYS","expected":"","target":"BulkInboundMeteringOrder","action":"prepare",
        "targetVersion":1,"mapping":{"reference":"templateCode"},"codeSuffix":"","nameSuffix":"","stage":1,"compensate":false}]}
        """;
    // 节点必须来自实际事件执行器，不能混入现场登记或未接通的专业服务。
    mvc.perform(get(path.replace("/studio","/operation-plans")).cookie(owner))
        .andExpect(status().isOk()).andExpect(jsonPath("$.triggers[0]").value("arrival"))
        .andExpect(jsonPath("$.mode").value("PREPARATION"))
        .andExpect(jsonPath("$.targets[0].defaultMapping.reference").value("taskNo"))
        .andExpect(jsonPath("$.targets[1].defaultMapping.reference").value("taskNo"))
        .andExpect(jsonPath("$.targets.length()").value(3))
        .andExpect(jsonPath("$.targets[*].nodes[*].operationId").value(org.hamcrest.Matchers.containsInAnyOrder(
            "BulkInboundQualityOrder.prepare","BulkInboundMeteringOrder.prepare","BulkWarehouseReceiptOrder.prepare")))
        .andExpect(jsonPath("$.targets[*].nodes[*].trigger").value(org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("BUSINESS_EVENT"))));
    String batch=mappedRule.replace("\"link\":","\"operations\":["+branches+"],\"link\":");
    studioPut(releasePath,owner,batch.replace("taskNo","vehiclePlate"),400);
    studioPut(releasePath,owner,batch.replace("BulkInboundMeteringOrder","BulkInboundQualityOrder"),400);
    studioPut(releasePath,owner,batch.replace("prepare","register_sample"),400);
    // 发布人不持有车次、派单、采样、计量和开单权限，发布本身不得要求运行授权。
    var publisher=configurationOnly(admin,UUID.fromString(tenant));
    mvc.perform(get("/api/business-objects/capabilities").cookie(publisher)).andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.code=='WORKFLOW')].references").isNotEmpty())
        .andExpect(jsonPath("$[?(@.code=='RELIABLE_EVENTS')]").isEmpty());
    studioPut(releasePath,publisher,batch,200);
    mvc.perform(get("/api/bulk-inbound-notices/"+notice+"/tasks").cookie(publisher))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/bulk-inbound-quality-orders:register-sample").param("taskNo","T").cookie(publisher))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/bulk-inbound-metering-orders:register-external").param("taskNo","T").cookie(publisher))
        .andExpect(status().isForbidden());
    data=data.replace("linkRevision\":2","linkRevision\":3").replace(template,id());
    studioPut(path+"/"+notice,owner,data,200);
    studioPut(path+"/"+notice,owner,data,409);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bw_inbound_task WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?) AND notice_id=UUID_TO_BIN(?)",
        Integer.class,tenant,request,notice)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_link_run WHERE tenant_id=UUID_TO_BIN(?) AND result_code='AUTO_SUCCESS'",
        Integer.class,tenant)).isEqualTo(1);
    // 仅消费受控事件，重入不应产生第二份待办，也不应形成任何现场凭证。
    var worker=new com.appnexus.platform.security.AuthorityEventWorker(preparationEvents,preparationOperations,true,preparationConsumers);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(?) AND source_id=UUID_TO_BIN(?)",Integer.class,tenant,request)).isEqualTo(3);
    var handler=preparationConsumers.stream().filter(c->"object-action".equals(c.consumerId())).findFirst().orElseThrow();
    for(int n=0;n<3;n++){
      var event=preparationEvents.claimAction().orElseThrow();
      var delivery=new com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery(event.id(),event.tenant(),
          com.appnexus.contracts.data.TransactionalBusinessEvents.Type.OBJECT_ACTION,UUID.fromString(event.aggregate()));
      assertThat(preparationEvents.consume(event,event.consumer(),event.tenant(),()->handler.consume(delivery))).isTrue();
      assertThat(preparationEvents.consume(event,event.consumer(),event.tenant(),()->handler.consume(delivery))).isFalse();
    }
    worker.processFirst();
    assertThat(jdbc.queryForList("SELECT kind FROM bw_inbound_preparation WHERE tenant_id=UUID_TO_BIN(?) AND task_id=UUID_TO_BIN(?)",String.class,tenant,request))
        .containsExactlyInAnyOrder("QUALITY","METER","RECEIPT");
    assertThat(jdbc.queryForObject("SELECT reference_code FROM bw_inbound_preparation WHERE tenant_id=UUID_TO_BIN(?) AND task_id=UUID_TO_BIN(?) AND kind='QUALITY'",String.class,tenant,request)).isEqualTo("T-"+request.replace("-",""));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bw_quality_order WHERE tenant_id=UUID_TO_BIN(?) AND active_task_id=UUID_TO_BIN(?)",Integer.class,tenant,request)).isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bw_metering_order WHERE tenant_id=UUID_TO_BIN(?) AND task_id=UUID_TO_BIN(?)",Integer.class,tenant,request)).isZero();
    mvc.perform(get("/api/bulk-inbound-workbench/queue").cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows[?(@.taskId=='"+request+"')].qualityPending").isNotEmpty())
        .andExpect(jsonPath("$.rows[?(@.taskId=='"+request+"')].meterPending").isNotEmpty());
    checkBrowser(owner,owner,request,"queue");
    // 真实现场凭证按类别消除待办，不应因采样同时隐藏未计量任务。
    mvc.perform(post("/api/bulk-inbound-quality-orders:register-sample").cookie(owner).with(csrf())
        .contentType("application/json").content("""
            {"taskId":"%s","taskVersion":0,"qualityNo":"Q-PREP","barcode":"S-PREP"}
            """.formatted(request))).andExpect(status().isOk());
    String row="$.rows[?(@.taskId=='"+request+"')]";
    mvc.perform(get("/api/bulk-inbound-workbench/queue").cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath(row+".meterPending").isNotEmpty())
        .andExpect(jsonPath("$.rows[?(@.taskId=='"+request+"' && @.qualityPending != null)]").isEmpty());
    mvc.perform(post("/api/bulk-inbound-metering-orders:register-external").cookie(owner).with(csrf())
        .contentType("application/json").content("""
            {"taskId":"%s","taskVersion":1,"meteringNo":"M-PREP","source":"RAIL_SCALE",
             "externalReference":"RAIL-PREP","netKg":"1250.1250"}
            """.formatted(request))).andExpect(status().isOk());
    mvc.perform(get("/api/bulk-inbound-workbench/queue").cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows[?(@.taskId=='"+request+"' && @.meterPending != null)]").isEmpty())
        .andExpect(jsonPath("$.rows[?(@.taskId=='"+request+"' && @.qualityPending != null)]").isEmpty());
    // 生成收货待办不能代开草稿；实际开单后只退出待办视图，保留派单历史。
    mvc.perform(get("/api/bulk-inbound-workbench/queue").cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath(row+".receiptPending").isNotEmpty())
        .andExpect(jsonPath(row+".receiptAudit.createdAt").isNotEmpty());
    mvc.perform(post("/api/bulk-inbound-receipt-orders:open-draft").cookie(owner).with(csrf())
        .contentType("application/json").content("""
            {"taskId":"%s","taskVersion":2}
            """.formatted(request))).andExpect(status().isOk());
    mvc.perform(get("/api/bulk-inbound-workbench/queue").cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$.rows[?(@.taskId=='"+request+"' && @.receiptPending != null)]").isEmpty());
    String trace=jdbc.queryForObject("SELECT BIN_TO_UUID(trace_id) FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(?) AND source_id=UUID_TO_BIN(?) LIMIT 1",
        String.class,tenant,request);
    var traceUrl=path.replace("/studio","/operation-plans/traces/")+trace;
    mvc.perform(get(traceUrl).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].receipts[?(@.service=='WORKFLOW')].state").value(org.hamcrest.Matchers.hasItem("APPROVED")))
        .andExpect(jsonPath("$[*].internalSource").isEmpty());
    mvc.perform(get(traceUrl).cookie(foreign)).andExpect(status().isForbidden());
    verifyDispatcher(admin,UUID.fromString(tenant),notice,foreign,path);
    studioPut(path,owner,rule.replace("AUTO","OFF").replace("revision\":1","revision\":3"),200);
    studioPut(path+"/"+notice,owner,data,409);
  }

  /** 通过真实成员与角色授权构造只有配置管理权限的发布账号。 */
  private Cookie configurationOnly(UUID admin,UUID tenant) throws Exception{
    var actor=account();
    administration.addMember(admin,tenant,actor);
    var context=new RoleManagement.Context(admin,tenant,null);
    var role=roles.create(context,new RoleManagement.Create("arrival_publisher","到场规则发布",null,100));
    var key=UUID.fromString(jdbc.queryForObject(
        "SELECT BIN_TO_UUID(id) FROM access_permission WHERE scope_type='TENANT' AND code='business.object.configuration:manage'",
        String.class));
    permissions.replaceAuthorization(context,role.id(),role.version(),Set.of(key),Set.of(),"只授予配置管理");
    var member=UUID.fromString(jdbc.queryForObject(
        "SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
        String.class,tenant.toString(),actor.toString()));
    var original=subjects.memberRoles(context,member);
    subjects.replaceMemberRoles(context,member,original.authorityVersion(),Set.of(role.id()),"独立配置角色");
    return session(actor,tenant);
  }

  /** 调度员仅持有来源读取、车次和派单权限。撤权后原委托不得继续写入。 */
  private void verifyDispatcher(UUID admin,UUID tenant,String notice,Cookie foreign,String studio) throws Exception {
    var dispatcher=account();
    administration.addMember(admin,tenant,dispatcher);
    var context=new RoleManagement.Context(admin,tenant,null);
    var role=roles.create(context,new RoleManagement.Create("arrival_dispatch","到场调度",null,100));
    var ids=new java.util.HashSet<UUID>();
    var policies=new java.util.HashSet<RolePermissionManagement.DataPolicy>();
    for(String code:List.of("warehousing.coil.stockbalance:read","warehousing.inboundtask:create_from_notice",
        "warehousing.inboundquality:prepare","warehousing.inboundmetering:prepare","warehousing.receipt:prepare")){
      var key=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM access_permission WHERE code=?",String.class,code));
      ids.add(key);
      policies.add(new RolePermissionManagement.DataPolicy(key,DataScopeAuthorization.ScopeType.ALL,
          code.substring(0,code.indexOf(':')),Set.of()));
    }
    var grant=permissions.replaceAuthorization(context,role.id(),role.version(),ids,policies,"验证分岗调度");
    var member=UUID.fromString(jdbc.queryForObject(
        "SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
        String.class,tenant.toString(),dispatcher.toString()));
    var original=subjects.memberRoles(context,member);
    subjects.replaceMemberRoles(context,member,original.authorityVersion(),Set.of(role.id()),"独立调度角色");
    var cookie=session(dispatcher,tenant);
    mvc.perform(get(studio).cookie(cookie)).andExpect(status().isForbidden());
    mvc.perform(get("/api/business-objects/capabilities").cookie(cookie)).andExpect(status().isForbidden());
    for(String endpoint:List.of("/api/bulk-inbound-quality-orders:register-sample",
        "/api/bulk-inbound-metering-orders:register-external"))
      mvc.perform(get(endpoint).cookie(cookie).param("taskNo","T")).andExpect(status().isForbidden());
    mvc.perform(post("/api/bulk-inbound-receipt-orders:open-draft").cookie(cookie).with(csrf())
        .contentType("application/json").content("""
            {"taskId":"%s","taskVersion":0}
            """.formatted(id()))).andExpect(status().isForbidden());
    String task=id(),url="/api/bulk-inbound-notices/"+notice+"/tasks";
    String body="{\"requestId\":\""+task+"\",\"identity\":\"OTHER\"}";
    mvc.perform(post(url).cookie(foreign).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isNotFound());
    for(int i=0;i<2;i++)mvc.perform(post(url).cookie(cookie).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isCreated());
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(?) AND source_id=UUID_TO_BIN(?)",
        Integer.class,tenant.toString(),task)).isEqualTo(3);
    var handler=preparationConsumers.stream().filter(c->"object-action".equals(c.consumerId())).findFirst().orElseThrow();
    var event=preparationEvents.claimAction().orElseThrow();
    var delivery=new com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery(event.id(),event.tenant(),
        com.appnexus.contracts.data.TransactionalBusinessEvents.Type.OBJECT_ACTION,UUID.fromString(event.aggregate()));
    // 领取顺序不固定，仅撤销当前投递所需的目标权限，保留调度和另一分支授权。
    String target=jdbc.queryForObject("SELECT target_type FROM business_object_action_job WHERE tenant_id=UUID_TO_BIN(?) AND event_id=UUID_TO_BIN(?)",
        String.class,tenant.toString(),event.id().toString());
    var resources=java.util.Map.of("BulkInboundQualityOrder","warehousing.inboundquality",
        "BulkInboundMeteringOrder","warehousing.inboundmetering","BulkWarehouseReceiptOrder","warehousing.receipt");
    String resource=resources.get(target);
    assertThat(resource).isNotNull();
    var remaining=new java.util.HashSet<>(ids);
    var scopes=new java.util.HashSet<>(policies);
    scopes.removeIf(policy->resource.equals(policy.resourceType())&&remaining.remove(policy.permissionId()));
    assertThat(remaining).hasSize(4);
    var revoked=permissions.replaceAuthorization(context,role.id(),grant.roleVersion(),remaining,scopes,"仅撤当前分支派单权限");
    org.assertj.core.api.Assertions.assertThatThrownBy(()->preparationEvents.consume(event,event.consumer(),tenant,
        ()->handler.consume(delivery))).isInstanceOfAny(SecurityException.class,com.appnexus.contracts.businessobject.BusinessObjects.Rejection.class);
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM bw_inbound_preparation WHERE tenant_id=UUID_TO_BIN(?) AND task_id=UUID_TO_BIN(?)",
        Integer.class,tenant.toString(),task)).isZero();
    for(int i=0;i<2;i++){
    var sibling=preparationEvents.claimAction().orElseThrow();
    var other=new com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery(sibling.id(),tenant,
        com.appnexus.contracts.data.TransactionalBusinessEvents.Type.OBJECT_ACTION,UUID.fromString(sibling.aggregate()));
    assertThat(preparationEvents.consume(sibling,sibling.consumer(),tenant,()->handler.consume(other))).isTrue();
    }
    var siblings=new java.util.HashSet<>(Set.of("QUALITY","METER","RECEIPT"));
    siblings.remove(java.util.Map.of("warehousing.inboundquality","QUALITY","warehousing.inboundmetering","METER",
        "warehousing.receipt","RECEIPT").get(resource));
    assertThat(jdbc.queryForList("SELECT kind FROM bw_inbound_preparation WHERE tenant_id=UUID_TO_BIN(?) AND task_id=UUID_TO_BIN(?)",
        String.class,tenant.toString(),task)).containsExactlyInAnyOrderElementsOf(siblings);
    permissions.replaceAuthorization(context,role.id(),revoked.roleVersion(),ids,policies,"恢复独立调度权限");
    assertThat(preparationEvents.consume(event,event.consumer(),tenant,()->handler.consume(delivery))).isTrue();
    assertThat(preparationEvents.consume(event,event.consumer(),tenant,()->handler.consume(delivery))).isFalse();
  }
  /** 通过真实角色授权验证三种模式及策略收回，字段目录不能跨租户暴露。 */
  private void verifyExtensionProtection(UUID admin,String tenant,UUID ownerId,Cookie owner,
      Cookie foreign,String path,String notice) throws Exception {
    String resource="extension."+TYPE;
    String metadata="/api/access/field-policy-metadata";
    mvc.perform(get(metadata).cookie(owner)).andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.field=='ext_count')]").isNotEmpty());
    mvc.perform(get(metadata).cookie(foreign)).andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.field=='ext_count')]").isEmpty());
    var ctx=new RoleManagement.Context(admin,UUID.fromString(tenant),null);
    var member=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
        String.class,tenant,ownerId.toString()));
    var role=roles.create(ctx,new RoleManagement.Create("studio_limit","扩展字段限制",null,101));
    var secondary=roles.create(ctx,new RoleManagement.Create("studio_secondary","扩展字段次级角色",null,102));
    var additional=permissions.replaceAuthorization(ctx,secondary.id(),secondary.version(),Set.of(),Set.of(),
        Set.of(new FieldSecurity.Policy(resource,"ext_count",FieldSecurity.Mode.READ_ONLY),
            new FieldSecurity.Policy(resource,"ext_arrival",FieldSecurity.Mode.HIDDEN)),"交叉角色限制");
    org.assertj.core.api.Assertions.assertThatThrownBy(()->permissions.replaceAuthorization(ctx,role.id(),
        role.version(),Set.of(),Set.of(),Set.of(new FieldSecurity.Policy(resource,"ext_unknown",FieldSecurity.Mode.HIDDEN)),
        "未知字段拒绝")).isInstanceOf(IllegalArgumentException.class);
    var assignment=subjects.memberRoles(ctx,member);
    var ids=new java.util.HashSet<>(assignment.roleIds());
    ids.add(role.id());
    ids.add(secondary.id());
    subjects.replaceMemberRoles(ctx,member,assignment.authorityVersion(),ids,"工作台字段保护验收");
    studioPut(path,owner,"""
        {"fieldKey":"_link","fieldType":"AUTO","label":"ext_arrival","revision":4}
        """,403);
    long version=role.version();
    for(var mode:FieldSecurity.Mode.values()){
      var saved=permissions.replaceAuthorization(ctx,role.id(),version,Set.of(),Set.of(),
          Set.of(new FieldSecurity.Policy(resource,"ext_count",mode)),"统一字段保护测试");
      version=saved.roleVersion();
      var response=mvc.perform(get(path+"/"+notice).cookie(owner)).andExpect(status().isOk())
          .andExpect(jsonPath("$.restrictions.ext_count").value(mode.name()));
      String values="$.values[?(@.fieldKey=='ext_count')].fieldValue";
      if(mode==FieldSecurity.Mode.HIDDEN)response.andExpect(jsonPath(values).isEmpty());
      else response.andExpect(jsonPath(values).value(org.hamcrest.Matchers.contains(mode==FieldSecurity.Mode.MASKED?"***":"41")));
      studioPut(path+"/"+notice,owner,"""
          {"fieldKey":"ext_count","value":"42","revision":1}
          """,403);
    }
    permissions.replaceAuthorization(ctx,role.id(),version,Set.of(),Set.of(),Set.of(),"解除限制");
    studioPut(path+"/"+notice,owner,"""
        {"fieldKey":"ext_count","value":"42","revision":1}
        """,403);
    permissions.replaceAuthorization(ctx,secondary.id(),additional.roleVersion(),Set.of(),Set.of(),Set.of(),"解除剩余限制");
    studioPut(path+"/"+notice,owner,"""
        {"fieldKey":"ext_count","value":"42","revision":1}
        """,200);
  }

  /** 所有写入经真实会话和 CSRF，逐项核对预期状态。 */
  private void studioPut(String path,Cookie session,String body,int expected) throws Exception{
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path)
        .cookie(session).with(csrf()).contentType("application/json").content(body)).andExpect(status().is(expected));
  }

  /** 可选真实浏览器验收，使用隔离容器和当前短期会话。 */
  private void checkBrowser(Cookie session,Cookie applicant,String notice,String... mode) throws Exception {
    var script=System.getProperty("inbound.approval.browser.script");
    if(script==null) return;
    var log=java.nio.file.Files.createTempFile("inbound-approval-browser-", ".log");
    var command=new java.util.ArrayList<>(List.of("python",script));
    command.addAll(List.of(mode));
    var browser=new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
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
    for(var child:List.of("BulkInboundTask","BulkInboundQualityOrder","BulkInboundMeteringOrder","BulkWarehouseReceiptOrder")){
      bindings.activate(platform,child,0,true);
      bindings.grant(platform,child,t,true);
    }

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
    // 已发布绑定阻断流程停用，即使调用人只管理流程也不能使对象指向失效版本。
    org.assertj.core.api.Assertions.assertThatThrownBy(()->workflow.disable(
        new WorkflowContext(t,owner.toString(),id()),definition,1,"验证在用阻断"))
        .hasMessageContaining("WORKFLOW_DEFINITION_IN_USE");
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
