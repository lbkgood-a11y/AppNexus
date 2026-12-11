package com.appnexus.platform;
import com.appnexus.platform.security.operation.OperationRegistry;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 正式过滤器、Cookie、CSRF、迁移及工作流桥接集成，测试账号和基础设施均隔离。 */
@SpringBootTest(
    properties = {"app.workflow.engine.enabled=true", "app.workflow.worker.enabled=false"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class WorkflowSecurityTest extends WorkflowDatabaseTestSupport {
  @Autowired OperationRegistry operationRegistry;
  @Autowired com.appnexus.contracts.workflow.WorkflowPlatform workflowPlatform;
 @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired com.appnexus.workflow.adapter.persistence.WorkflowRecordMapper workbenchMapper;

  @Autowired
  com.appnexus.platform.persistence.organization.OrganizationAdministratorBootstrap bootstrap;

  @Autowired
  @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
  org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping apiRoutes;

  /** 真实组合应用只保留历史记录，退役接口、菜单和权限均不可再用。 */
  @Test void leavePocDoesNotExposeRoutesOrActivePermissions() {
    org.assertj.core.api.Assertions.assertThat(apiRoutes.getHandlerMethods().keySet().stream()
        .flatMap(mapping->mapping.getPatternValues().stream()))
        .noneMatch(path->path.startsWith("/api/leave-poc"));
    org.assertj.core.api.Assertions.assertThat(
        com.appnexus.platform.configuration.NavigationPages.findRoute("workflow/leave")).isNull();
    org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
        "SELECT COUNT(*) FROM platform_menu WHERE component_key='workflow/leave' AND enabled=TRUE",Integer.class)).isZero();
    org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject(
        "SELECT COUNT(*) FROM access_permission WHERE resource='leave.request' AND enabled=TRUE",Integer.class)).isZero();
  }

  /** 菜单拆分不扩大任务工作台的管理权限，设计器仍以read为独立入口门槛。 */
  @Test void designerHasIndependentRegisteredPageAndOperationBoundary(){
    var page=com.appnexus.platform.configuration.NavigationPages.find("workflow/designer");
    org.assertj.core.api.Assertions.assertThat(page.path()).isEqualTo("/workflow/designer");
    org.assertj.core.api.Assertions.assertThat(page.permission()).isEqualTo("workflow:read");
    org.assertj.core.api.Assertions.assertThat(operationRegistry.permissions("workflow/index")).doesNotContain("workflow:edit","workflow:publish");
    org.assertj.core.api.Assertions.assertThat(operationRegistry.permissions("workflow/designer")).containsExactlyInAnyOrder("workflow:read","workflow:edit","workflow:publish");
    org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("SELECT permission_code FROM platform_menu WHERE component_key='workflow/designer'",String.class)).isEqualTo("workflow:read");
  }
  @Test
  void tenantAdminCanManageDraftsWhileMemberCannotAndCsrfIsRequired() throws Exception {
    String account = UUID.randomUUID().toString(),
        tenant = UUID.randomUUID().toString(),
        member = UUID.randomUUID().toString();
    jdbc.update(
        "INSERT INTO identity_account(id,username,display_name,password_hash)"
            + " VALUES(UUID_TO_BIN(?),?,'workflow-test','unused')",
        account,
        "workflow-" + account);
    jdbc.update(
        "INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'workflow-test')", tenant);
    jdbc.update(
        "INSERT INTO tenant_member(id,tenant_id,account_id)"
            + " VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",
        member,
        tenant,
        account);
    // 固定账号可以在没有人员档案的情况下通过候选校验，跨租户及其他账号仍拒绝。
    var context = new com.appnexus.contracts.workflow.WorkflowContext(tenant, account, UUID.randomUUID().toString());
    org.assertj.core.api.Assertions.assertThat(workflowPlatform.candidate(context, null, "MEMBER", account)).isTrue();
    org.assertj.core.api.Assertions.assertThat(workflowPlatform.candidate(context, null, "MEMBER", UUID.randomUUID().toString())).isFalse();
    var foreign = new com.appnexus.contracts.workflow.WorkflowContext(UUID.randomUUID().toString(), account, UUID.randomUUID().toString());
    org.assertj.core.api.Assertions.assertThat(workflowPlatform.candidate(foreign, null, "MEMBER", account)).isFalse();
    var selected =
        mvc.perform(
                post("/bff/tenants/current")
                    .with(authenticated(account, 0))
                    .with(csrf())
                    .contentType("application/json")
                    .content("{\"tenantId\":\"" + tenant + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    var cookie = selected.getResponse().getCookie("JSESSIONID");
    mvc.perform(get("/api/workflow/definitions").cookie(cookie)).andExpect(status().isForbidden());
    mvc.perform(get("/api/workflow/tasks").cookie(cookie)).andExpect(status().isOk())
        .andExpect(jsonPath("$").isArray());
    seedWorkbench(tenant, account);
    mvc.perform(get("/api/workflow/tasks").param("page", "7").param("zone", "UTC").cookie(cookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(5))
        .andExpect(jsonPath("$.items[4].object_id").value("oldest-workflow-task"))
        .andExpect(jsonPath("$.total").value(125)).andExpect(jsonPath("$.overview.todo").value(125))
        .andExpect(jsonPath("$.overview.overdue").value(125));
    mvc.perform(get("/api/workflow/tasks").param("page", "1")
            .param("keyword", "oldest-workflow-task").cookie(cookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
    var ungranted = new com.appnexus.workflow.application.WorkflowRuntime.WorkbenchQuery(
        tenant, account, "todo", null, null, null, null, null, false, 20, 0);
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> workbenchMapper.workbenchCount(ungranted))
        .rootCause().isInstanceOfSatisfying(com.appnexus.error.AppException.class, failure -> {
            org.assertj.core.api.Assertions.assertThat(failure.getMessage()).isEqualTo("SCOPED_WRITE_PLAN_REQUIRED");
            org.assertj.core.api.Assertions.assertThat(failure.reason().name()).isEqualTo("SERVICE_READ_GRANT_MISSING");
        });
    mvc.perform(get("/api/workflow/tasks").param("page", "1").param("pageSize", "101").cookie(cookie))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/workflow/tasks").param("page", "1").param("view", "instances").cookie(cookie))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/workflow/instances").param("page", "1").cookie(cookie))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/operations/Unknown.read/objects/"+UUID.randomUUID()+"/diagnostics").cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("NOT_CHECKED"));
    mvc.perform(get("/api/workflow/configuration").cookie(cookie)).andExpect(status().isForbidden());
    bootstrap.initialize(UUID.fromString(tenant), UUID.fromString(member));
    mvc.perform(get("/api/workflow/definitions").cookie(cookie)).andExpect(status().isOk());
    mvc.perform(get("/api/workflow/configuration").cookie(cookie)).andExpect(status().isOk())
        .andExpect(jsonPath("$.documents[*].profile.objectType",org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("LeaveRequest"))))
        .andExpect(jsonPath("$.options.members[0].name").value("workflow-test"));
    String body =
        "{\"revision\":-1,\"model\":{\"name\":\"Draft\",\"objectType\":\"Document\",\"purpose\":\"Review\",\"mode\":\"APPROVAL\",\"entryCapability\":\"none\",\"nodes\":[],\"edges\":[],\"matches\":[],\"terminalActions\":{}}}";
    mvc.perform(
            put("/api/workflow/definitions/draft")
                .cookie(cookie)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isForbidden());
    mvc.perform(
            put("/api/workflow/definitions/draft")
                .cookie(cookie)
                .with(csrf())
                .contentType("application/json")
                .content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    String key = UUID.randomUUID().toString();
    for (int attempt = 0; attempt < 2; attempt++)
      mvc.perform(
              put("/api/workflow/definitions/draft")
                  .cookie(cookie)
                  .with(csrf())
                  .header("Idempotency-Key", key)
                  .contentType("application/json")
                  .content(body))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.revision").value(0));
    mvc.perform(
            post("/api/workflow/definitions/draft/publish")
                .cookie(cookie)
                .with(csrf())
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType("application/json")
                .content("{\"revision\":0}"))
        .andExpect(status().isBadRequest());
    jdbc.update("UPDATE tenant_member SET enabled=FALSE WHERE id=UUID_TO_BIN(?)", member);
    mvc.perform(get("/api/workflow/tasks").cookie(cookie)).andExpect(status().isConflict());
    mvc.perform(get("/api/workflow/tasks").param("page", "1").cookie(cookie))
        .andExpect(status().isConflict());
  }

  /** 用全量迁移后的真实表验证 HTTP 分页和统计，跨租户和其他账号数据与前端不可见。 */
  private void seedWorkbench(String tenant, String actor) {
    var instanceRows = new ArrayList<Object[]>();
    var taskRows = new ArrayList<Object[]>();
    for (int index = 0; index < 127; index++) {
      String rowTenant = index == 125 ? UUID.randomUUID().toString() : tenant;
      String rowActor = index == 126 ? UUID.randomUUID().toString() : actor;
      String id = UUID.randomUUID().toString();
      String object = index == 0 || index >= 125 ? "oldest-workflow-task" : "other-" + index;
      instanceRows.add(new Object[]{rowTenant, id, object, rowActor});
      taskRows.add(new Object[]{rowTenant, id, id, rowActor, index});
    }
    jdbc.batchUpdate("""
        INSERT INTO wf_instance(tenant_id,id,definition_id,definition_version,object_type,
          object_id,object_version,purpose,organization_id,starter,snapshot)
        VALUES (?,?,'fixture',1,'TestDocument',?,1,'fixture','fixture',?,'{}')
        """, instanceRows);
    jdbc.batchUpdate("""
        INSERT INTO wf_task(tenant_id,id,instance_id,node_id,node_name,actor,deadline,created_at)
        VALUES (?,?,?,'review','Review',?,UTC_DATE()-INTERVAL 1 DAY,
          TIMESTAMPADD(SECOND,?,'2024-01-01 00:00:00'))
        """, taskRows);
  }
}
