package com.appnexus.platform;

import com.appnexus.platform.configuration.ErrorMessageManagement;
import com.appnexus.platform.configuration.ScheduledTaskManagement;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 使用真实 MySQL 和会话过滤器验证页面调用的 API 及进程内触发。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@AutoConfigureMockMvc
class ScheduledTaskHttpTest extends DatabaseTestSupport {
    private static final String PATH = "/api/configuration/scheduled-tasks";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MyBatisPlatformAdministration administration;
    @Autowired PasswordEncoder encoder;
    @Autowired java.util.List<com.appnexus.contracts.businessobject.BusinessObjects.Provider> providers;
    @Autowired com.appnexus.platform.authorization.RoleManagement testRoles;
    @Autowired com.appnexus.platform.authorization.RolePermissionManagement testPermissions;
    @Autowired com.appnexus.platform.authorization.SubjectRoleManagement testSubjects;
    @Autowired ScheduledTaskManagement tasks;
    @Autowired ErrorMessageManagement errorMessages;

    /** 逐对象核对数据库列，验证计划、目录及执行的原始输入拒绝和返回投影。 */
    @Test void fieldModelsMatchTablesAndHttpOperations() throws Exception {
        administration.initializeAdministrator("admin-test");
        var actor=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));
        var owner=tenant(actor);
        var platform=session(actor,null).cookie();
        var tables=java.util.Map.of(
                "ScheduledTaskCatalog",java.util.List.of("scheduled_task_catalog","scheduled_task_catalog_tenant"),
                "ScheduledTaskPlan",java.util.List.of("scheduled_task_plan"),
                "ScheduledTaskExecution",java.util.List.of("scheduled_task_execution","scheduled_task_attempt"));
        for(var provider:providers) {
            var descriptor=provider.descriptor();
            if(!tables.containsKey(descriptor.objectType()))continue;
            var model=provider.fieldModel().orElseThrow();
            assertThat(model.operations().keySet()).containsExactlyInAnyOrderElementsOf(descriptor.operations().stream().map(op->op.operationCode()).toList());
            for(var table:tables.get(descriptor.objectType())){
                var expected=jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table);
                assertThat(expected).isNotEmpty();
                var actual=model.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+"."))
                        .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
                assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
            }
        }
        var catalogPath="/bff/platform/scheduled-catalog";
        String code="field-"+UUID.randomUUID();
        String draft="{\"code\":\""+code+"\",\"nameZh\":\"检查\",\"nameEn\":\"Check\",\"targetKey\":\"system.database-check\"}";
        mvc.perform(post(catalogPath).cookie(platform).with(csrf()).contentType("application/json")
                .content(draft.replace("\"code\":","\"enabled\":true,\"code\":"))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scheduled_task_catalog WHERE code=?",Integer.class,code)).isZero();
        String created=mvc.perform(post(catalogPath).cookie(platform).with(csrf()).contentType("application/json").content(draft))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.draft.code").value(code)).andExpect(jsonPath("$.targetVersion").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        var catalog=JsonMapper.builder().build().readTree(created).get("id").asString();
        mvc.perform(put(catalogPath+"/"+catalog+"/tenants/"+owner.tenant()).cookie(platform).with(csrf()).contentType("application/json")
                .content("{\"revision\":1,\"open\":true}")).andExpect(status().isOk());
        mvc.perform(put(catalogPath+"/"+catalog+"/enabled").cookie(platform).with(csrf()).contentType("application/json")
                .content("{\"revision\":2,\"enabled\":true}")).andExpect(status().isOk());
        mvc.perform(get(catalogPath+"/"+catalog+"/tenants").cookie(platform)).andExpect(status().isOk()).andExpect(jsonPath("$[0]").value(owner.tenant().toString()));
        String definition="{\"name\":\"检查\",\"startsAt\":\""+Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.MINUTES)+"\",\"intervalMinutes\":1,\"catalogId\":\""+catalog+"\"}";
        String plan=mvc.perform(post(PATH).cookie(owner.cookie()).with(csrf()).contentType("application/json").content(definition))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.definition.catalogId").value(catalog)).andExpect(jsonPath("$.tenantId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        var id=JsonMapper.builder().build().readTree(plan).get("id").asString();
        mvc.perform(put(PATH+"/"+id).cookie(owner.cookie()).with(csrf()).contentType("application/json")
                .content("{\"revision\":1,\"definition\":"+definition.replace("\"name\":","\"ownerId\":\"x\",\"name\":")+"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT revision FROM scheduled_task_plan WHERE id=UUID_TO_BIN(?)",Long.class,id)).isEqualTo(1L);
        var runs=PATH+"/"+id+"/runs";
        mvc.perform(post(runs).cookie(owner.cookie()).with(csrf()).contentType("application/json").content("{\"status\":\"SUCCEEDED\"}")).andExpect(status().isBadRequest());
        mvc.perform(get(runs).cookie(owner.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post(runs).cookie(owner.cookie()).with(csrf()).contentType("application/json").content("{\"requestKey\":\""+UUID.randomUUID()+"\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED")).andExpect(jsonPath("$.requestFingerprint").doesNotExist());
        mvc.perform(get(runs).cookie(owner.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("SUCCEEDED")).andExpect(jsonPath("$[0].leaseToken").doesNotExist());
    }

    /** 创建、启停、跨租户拒绝和幂等立即执行走真实 HTTP 门禁；用到期游标验证自动执行。 */
    @Test
    void planRunsManuallyAndAutomaticallyWithTenantIsolation() throws Exception {
        administration.initializeAdministrator("admin-test");
        var actor = UUID.fromString(jdbc.queryForObject(
            "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class));
        var owner = tenant(actor);
        var foreign = tenant(actor);
        var ordinaryAccount = account(actor);
        administration.addMember(actor, owner.tenant(), ordinaryAccount);
        var ordinary = session(ordinaryAccount, owner.tenant());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).cookie(ordinary.cookie())).andExpect(status().isForbidden());

        var catalogPath = "/bff/platform/scheduled-catalog";
        var platform = session(actor, null).cookie();
        mvc.perform(get(catalogPath).cookie(owner.cookie())).andExpect(status().isForbidden());
        var draft = """
            {"code":"check-%s","nameZh":"数据库检查目录项","nameEn":"Database check catalog entry","targetKey":"system.database-check"}
            """.formatted(UUID.randomUUID());
        var created = mvc.perform(post(catalogPath).cookie(platform).with(csrf())
            .contentType("application/json").content(draft))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.enabled").value(false))
            .andReturn().getResponse().getContentAsString();
        var catalog = JsonMapper.builder().build().readTree(created).get("id").asString();
        var directoryEntry = catalogPath + "/" + catalog;
        var bindingPath = directoryEntry + "/tenants/" + owner.tenant();
        mvc.perform(put(bindingPath).cookie(platform).with(csrf()).contentType("application/json")
            .content("{\"revision\":1,\"open\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(2));
        mvc.perform(put(directoryEntry + "/enabled").cookie(platform).with(csrf()).contentType("application/json")
            .content("{\"revision\":2,\"enabled\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(3));
        var optionsPath = PATH + "/catalog-options";
        mvc.perform(get(optionsPath).cookie(owner.cookie())).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(catalog));
        mvc.perform(get(optionsPath).cookie(foreign.cookie())).andExpect(status().isOk())
            .andExpect(jsonPath("$").isEmpty());

        var next = Instant.now().plusSeconds(120).truncatedTo(ChronoUnit.MINUTES);
        var definition = """
            {"name":"Schedule check","startsAt":"%s","intervalMinutes":1,"catalogId":"%s"}
            """.formatted(next, catalog);
        mvc.perform(post(PATH + "/preview").cookie(owner.cookie()).with(csrf())
            .contentType("application/json").content(definition))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value(next.toString()));
        mvc.perform(post(PATH).cookie(foreign.cookie()).with(csrf())
            .contentType("application/json").content(definition)).andExpect(status().isNotFound());
        var response = mvc.perform(post(PATH).cookie(owner.cookie()).with(csrf())
            .contentType("application/json").content(definition))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.enabled").value(false))
            .andExpect(jsonPath("$.definition.catalogId").value(catalog))
            .andReturn().getResponse().getContentAsString();
        var id = JsonMapper.builder().build().readTree(response).get("id").asString();
        mvc.perform(get(PATH).cookie(owner.cookie())).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get(PATH).cookie(foreign.cookie())).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(PATH + "/" + id + "/runs").cookie(foreign.cookie())).andExpect(status().isNotFound());

        var runPath = PATH + "/" + id + "/runs";
        var executionModel=new com.appnexus.platform.appapi.configuration.ScheduledTaskExecutionDeclaration().fieldModel().orElseThrow();
        for(String table:java.util.List.of("scheduled_task_execution","scheduled_task_attempt")) {
            var columns=executionModel.fields().values().stream().map(field->field.source())
                    .filter(source->source.startsWith(table+".")).map(source->source.substring(table.length()+1,source.indexOf('，')))
                    .collect(java.util.stream.Collectors.toSet());
            org.assertj.core.api.Assertions.assertThat(columns).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
        }
        int executionsBefore=jdbc.queryForObject("SELECT COUNT(*) FROM scheduled_task_execution WHERE plan_id=UUID_TO_BIN(?)",Integer.class,id);
        mvc.perform(post(runPath).cookie(owner.cookie()).with(csrf()).contentType("application/json")
                .content("{\"requestKey\":\""+UUID.randomUUID()+"\",\"status\":\"SUCCEEDED\"}")).andExpect(status().isBadRequest());
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scheduled_task_execution WHERE plan_id=UUID_TO_BIN(?)",Integer.class,id)).isEqualTo(executionsBefore);
        var runRequest = """
            {"requestKey":"%s"}
            """.formatted(UUID.randomUUID());
        mvc.perform(post(runPath).cookie(ordinary.cookie()).with(csrf()).contentType("application/json").content(runRequest))
            .andExpect(status().isForbidden());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(runPath).cookie(owner.cookie()).with(csrf()).contentType("application/json").content(runRequest))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.triggerSource").value("MANUAL"));
        }
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM scheduled_task_execution WHERE plan_id=UUID_TO_BIN(?)", Integer.class, id)).isEqualTo(1);

        mvc.perform(put(bindingPath).cookie(platform).with(csrf()).contentType("application/json")
            .content("{\"revision\":3,\"open\":false}")).andExpect(status().isOk());
        mvc.perform(post(runPath).cookie(owner.cookie()).with(csrf()).contentType("application/json")
            .content("{\"requestKey\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isNotFound());
        mvc.perform(put(bindingPath).cookie(platform).with(csrf()).contentType("application/json")
            .content("{\"revision\":4,\"open\":true}")).andExpect(status().isOk());

        var enablePath = PATH + "/" + id + "/enabled";
        mvc.perform(put(enablePath).cookie(owner.cookie()).with(csrf()).contentType("application/json")
            .content("{\"revision\":1,\"enabled\":true}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.nextTriggerAt").value(next.toString()));
        mvc.perform(put(enablePath).cookie(owner.cookie()).with(csrf()).contentType("application/json")
            .content("{\"revision\":1,\"enabled\":false}")).andExpect(status().isConflict());

        // 隔离数据库夹具将计划移到本分钟，避免等待真实时钟跨分钟。
        jdbc.update("""
            UPDATE scheduled_task_plan SET starts_at=DATE_FORMAT(CURRENT_TIMESTAMP(),'%Y-%m-%d %H:%i:00'),
                next_trigger_at=DATE_FORMAT(CURRENT_TIMESTAMP(),'%Y-%m-%d %H:%i:00') WHERE id=UUID_TO_BIN(?)
            """, id);
        tasks.scan();
        tasks.scan();
        mvc.perform(get(runPath).cookie(owner.cookie())).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].triggerSource").value("SCHEDULE"))
            .andExpect(jsonPath("$[0].status").value("SUCCEEDED"))
            .andExpect(jsonPath("$[1].triggerSource").value("MANUAL"));
        assertThat(jdbc.queryForObject("""
            SELECT COUNT(*) FROM scheduled_task_attempt a JOIN scheduled_task_execution e ON a.execution_id=e.id
            WHERE e.plan_id=UUID_TO_BIN(?)
            """, Integer.class, id)).isEqualTo(2);

        // 审计投影与受控错误码（C09/审计）
        mvc.perform(get(catalogPath).cookie(platform))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].audit.createdByName").isNotEmpty())
            .andExpect(jsonPath("$[0].audit.createdAt").isNotEmpty());
        mvc.perform(get(PATH).cookie(owner.cookie()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].audit.createdByName").value("Schedule test"))
            .andExpect(jsonPath("$[0].audit.createdAt").isNotEmpty());

        mvc.perform(post(catalogPath).cookie(platform).with(csrf()).contentType("application/json")
            .content("{\"code\":\"INVALID_UPPER\",\"nameZh\":\"无效\",\"nameEn\":\"Invalid\",\"targetKey\":\"system.database-check\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SCHEDULED_TASK_CATALOG_INVALID"));
        mvc.perform(post(catalogPath).cookie(platform).with(csrf()).contentType("application/json").content(draft))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULED_TASK_CATALOG_CONFLICT"));
        mvc.perform(put(directoryEntry + "/enabled").cookie(platform).with(csrf()).contentType("application/json")
            .content("{\"revision\":1,\"enabled\":false}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULED_TASK_CATALOG_CONFLICT"));
        mvc.perform(get(catalogPath + "/" + UUID.randomUUID() + "/tenants").cookie(platform))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SCHEDULED_TASK_CATALOG_MISSING"));

        mvc.perform(post(PATH).cookie(owner.cookie()).with(csrf()).contentType("application/json")
            .content("{\"name\":\"\",\"startsAt\":\"" + next + "\",\"intervalMinutes\":0}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SCHEDULED_TASK_INVALID"));
        mvc.perform(get(PATH + "/" + UUID.randomUUID() + "/runs").cookie(owner.cookie()))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SCHEDULED_TASK_MISSING"));
        mvc.perform(put(enablePath).cookie(owner.cookie()).with(csrf()).contentType("application/json")
            .content("{\"revision\":1,\"enabled\":false}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULED_TASK_CONFLICT"));

        var registeredCodes = errorMessages.list(actor, null, true).stream()
            .map(ErrorMessageManagement.Entry::code).toList();
        assertThat(registeredCodes).contains(
            "SCHEDULED_TASK_INVALID", "SCHEDULED_TASK_MISSING", "SCHEDULED_TASK_CONFLICT",
            "SCHEDULED_TASK_CATALOG_INVALID", "SCHEDULED_TASK_CATALOG_MISSING", "SCHEDULED_TASK_CATALOG_CONFLICT");

        // 停用成员、撤权及过期会话凭据版本均应被真实 HTTP 门禁拒绝（G05）
        var staleCred = session(owner.account(), owner.tenant(), 999L);
        mvc.perform(get(PATH).cookie(staleCred.cookie())).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE tenant_member SET enabled=FALSE WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
            owner.tenant().toString(), ordinaryAccount.toString());
        mvc.perform(get(PATH).cookie(ordinary.cookie())).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("TENANT_REQUIRED"));
        mvc.perform(post(runPath).cookie(ordinary.cookie()).with(csrf()).contentType("application/json").content(runRequest))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TENANT_REQUIRED"));
        // 成员重新启用后仍无任何授权；已授权成员撤权并刷新版本后亦被拒绝
        jdbc.update("UPDATE tenant_member SET enabled=TRUE WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
            owner.tenant().toString(), ordinaryAccount.toString());
        mvc.perform(get(PATH).cookie(ordinary.cookie())).andExpect(status().isForbidden());
        // 当前成员无角色，先通过统一授权 API 赋予独立读取角色，再撤销同一来源并复查原会话。
        var authContext=new com.appnexus.platform.authorization.RoleManagement.Context(actor,owner.tenant(),null);
        var role=testRoles.create(authContext,new com.appnexus.platform.authorization.RoleManagement.Create(
                "sched_"+UUID.randomUUID().toString().replace("-",""),"计划读取验证",null,100));
        var read=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM access_permission WHERE scope_type='TENANT' AND code='configuration.scheduledtask:read'",String.class));
        testPermissions.replace(authContext,role.id(),role.version(),java.util.Set.of(read),"赋予计划读取权限");
        var ordinaryMember=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
                String.class,owner.tenant().toString(),ordinaryAccount.toString()));
        var assignment=testSubjects.memberRoles(authContext,ordinaryMember);
        var assigned=testSubjects.replaceMemberRoles(authContext,ordinaryMember,assignment.authorityVersion(),java.util.Set.of(role.id()),"配置计划只读角色");
        mvc.perform(get(PATH).cookie(ordinary.cookie())).andExpect(status().isOk());
        testSubjects.replaceMemberRoles(authContext,ordinaryMember,assigned.authorityVersion(),java.util.Set.of(),"撤销计划只读角色");
        mvc.perform(get(PATH).cookie(ordinary.cookie())).andExpect(status().isForbidden());
        // 上下文版本来自租户选择，独立验证陈旧选择版本被拒绝。
        mvc.perform(get(PATH).cookie(ordinary.cookie()).header("X-Tenant-Context-Version","0")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("TENANT_CONTEXT_CHANGED"));
        var refreshedRevoked = session(ordinaryAccount, owner.tenant(), 0L, 2L);
        mvc.perform(get(PATH).cookie(refreshedRevoked.cookie())).andExpect(status().isForbidden());
    }

    /** 多副本并发扫描同批到期计划时仅产生单次执行且不互锁阻塞，单计划异常不饿死同批其余计划（C05/C06）。 */
    @Test
    void concurrentScansDeduplicateAcrossReplicasAndCatalogQueriesUseIndexes() throws Exception {
        administration.initializeAdministrator("admin-test");
        var actor = UUID.fromString(jdbc.queryForObject(
            "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class));
        var ownerA = tenant(actor);
        var ownerB = tenant(actor);
        var platform = session(actor, null).cookie();

        // 验证目录及开放租户查询真实执行计划命中索引（C06：填充代表性样本行数后再分析）
        var sampleCatalogs = new java.util.ArrayList<Object[]>(1000);
        for (int index = 0; index < 1000; index++) {
            sampleCatalogs.add(new Object[] { UUID.randomUUID().toString(), "sample-%04d-%s".formatted(index, UUID.randomUUID()) });
        }
        jdbc.batchUpdate("""
            INSERT INTO scheduled_task_catalog(id,code,name_zh,name_en,target_key,target_version,default_parameters,enabled)
            VALUES(UUID_TO_BIN(?),?,'样本目录','Sample catalog','system.database-check',1,JSON_OBJECT(),TRUE)
            """, sampleCatalogs);
        var targetCatalog = String.valueOf(sampleCatalogs.getFirst()[0]);
        var sampleBindings = new java.util.ArrayList<Object[]>(200);
        for (int index = 0; index < 200; index++) {
            var sampleTenant = UUID.randomUUID().toString();
            jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),?)", sampleTenant, "样本租户-" + index);
            sampleBindings.add(new Object[] { UUID.randomUUID().toString(), targetCatalog, sampleTenant });
        }
        jdbc.batchUpdate("""
            INSERT INTO scheduled_task_catalog_tenant(id,catalog_id,tenant_id,enabled)
            VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),TRUE)
            """, sampleBindings);
        jdbc.execute("ANALYZE TABLE scheduled_task_catalog, scheduled_task_catalog_tenant");

        var catalogExplain = jdbc.queryForList(
            "EXPLAIN SELECT BIN_TO_UUID(id),code,name_zh,name_en,target_key,enabled,revision FROM scheduled_task_catalog WHERE UUID_TO_BIN(?) IS NOT NULL ORDER BY code LIMIT 50 OFFSET 0",
            actor.toString());
        assertThat(catalogExplain).isNotEmpty();
        System.out.println("Catalog EXPLAIN: " + catalogExplain.getFirst());

        var future = Instant.now().plusSeconds(180).truncatedTo(ChronoUnit.MINUTES);
        var planARes = mvc.perform(post(PATH).cookie(ownerA.cookie()).with(csrf()).contentType("application/json")
            .content("{\"name\":\"Concurrent A\",\"startsAt\":\"" + future + "\",\"intervalMinutes\":1}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var planBRes = mvc.perform(post(PATH).cookie(ownerB.cookie()).with(csrf()).contentType("application/json")
            .content("{\"name\":\"Concurrent B\",\"startsAt\":\"" + future + "\",\"intervalMinutes\":1}"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var planA = JsonMapper.builder().build().readTree(planARes).get("id").asString();
        var planB = JsonMapper.builder().build().readTree(planBRes).get("id").asString();
        mvc.perform(put(PATH + "/" + planA + "/enabled").cookie(ownerA.cookie()).with(csrf()).contentType("application/json")
            .content("{\"revision\":1,\"enabled\":true}")).andExpect(status().isOk());
        mvc.perform(put(PATH + "/" + planB + "/enabled").cookie(ownerB.cookie()).with(csrf()).contentType("application/json")
            .content("{\"revision\":1,\"enabled\":true}")).andExpect(status().isOk());

        jdbc.update("""
            UPDATE scheduled_task_plan SET starts_at=DATE_FORMAT(CURRENT_TIMESTAMP(),'%Y-%m-%d %H:%i:00'),
                next_trigger_at=DATE_FORMAT(CURRENT_TIMESTAMP(),'%Y-%m-%d %H:%i:00')
            WHERE id IN (UUID_TO_BIN(?), UUID_TO_BIN(?))
            """, planA, planB);

        // 在同一个租户再加一条失效目录引用计划模拟单计划异常，验证同批其余租户计划仍正常执行。
        var brokenPlan = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO scheduled_task_plan(id,tenant_id,name,target_type,target_key,target_version,parameters,
                trigger_kind,time_zone,starts_at,interval_minutes,next_trigger_at,timeout_seconds,enabled)
            VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'Broken target','ACTION','system.database-check',1,JSON_OBJECT(),
                'ONCE','UTC',DATE_FORMAT(CURRENT_TIMESTAMP(),'%Y-%m-%d %H:%i:00'),NULL,
                DATE_FORMAT(CURRENT_TIMESTAMP(),'%Y-%m-%d %H:%i:00'),5,TRUE)
            """, brokenPlan, ownerA.tenant().toString());
        // 故意将该计划置为坏目录（空 daily_time 但 target_key 改为非法值绕过，仅用单元测试验证隔离；这里用未开放目录检查替代）：
        var disabledCatalog = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO scheduled_task_catalog(id,code,name_zh,name_en,target_key,target_version,default_parameters,enabled)
            VALUES(UUID_TO_BIN(?),?,'停用检查','Disabled check','system.database-check',1,JSON_OBJECT(),FALSE)
            """, disabledCatalog, "disabled-" + disabledCatalog);
        jdbc.update("UPDATE scheduled_task_plan SET catalog_id=UUID_TO_BIN(?) WHERE id=UUID_TO_BIN(?)", disabledCatalog, brokenPlan);

        var openTenantsExplain = jdbc.queryForList(
            "EXPLAIN SELECT BIN_TO_UUID(tenant_id) FROM scheduled_task_catalog_tenant WHERE catalog_id=UUID_TO_BIN(?) AND enabled=TRUE AND UUID_TO_BIN(?) IS NOT NULL ORDER BY tenant_id",
            targetCatalog, actor.toString());
        assertThat(openTenantsExplain).isNotEmpty();
        assertThat(String.valueOf(openTenantsExplain.getFirst().get("key"))).isEqualTo("uk_scheduled_task_catalog_tenant");

        var catalogAnalyze = jdbc.queryForList(
            "EXPLAIN ANALYZE SELECT BIN_TO_UUID(id),code,name_zh,name_en,target_key,enabled,revision FROM scheduled_task_catalog WHERE UUID_TO_BIN(?) IS NOT NULL ORDER BY code LIMIT 50 OFFSET 0",
            actor.toString());
        assertThat(catalogAnalyze).isNotEmpty();
        System.out.println("Catalog EXPLAIN ANALYZE: " + catalogAnalyze.getFirst().values());
        var openAnalyze = jdbc.queryForList(
            "EXPLAIN ANALYZE SELECT BIN_TO_UUID(tenant_id) FROM scheduled_task_catalog_tenant WHERE catalog_id=UUID_TO_BIN(?) AND enabled=TRUE AND UUID_TO_BIN(?) IS NOT NULL ORDER BY tenant_id",
            targetCatalog, actor.toString());
        assertThat(openAnalyze).isNotEmpty();
        System.out.println("Catalog openTenants EXPLAIN ANALYZE: " + openAnalyze.getFirst().values());

        var barrier = new CyclicBarrier(2);
        var done = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            List<Future<?>> futures = List.of(
                pool.submit(() -> { barrier.await(10, TimeUnit.SECONDS); tasks.scan(); done.countDown(); return null; }),
                pool.submit(() -> { barrier.await(10, TimeUnit.SECONDS); tasks.scan(); done.countDown(); return null; })
            );
            assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
            for (var futureTask : futures) futureTask.get(5, TimeUnit.SECONDS);
        }

        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM scheduled_task_execution WHERE plan_id=UUID_TO_BIN(?) AND trigger_source='SCHEDULE' AND status='SUCCEEDED'",
            Integer.class, planA)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM scheduled_task_execution WHERE plan_id=UUID_TO_BIN(?) AND trigger_source='SCHEDULE' AND status='SUCCEEDED'",
            Integer.class, planB)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM scheduled_task_execution WHERE plan_id=UUID_TO_BIN(?) AND status='SKIPPED' AND failure_code='CATALOG_UNAVAILABLE'",
            Integer.class, brokenPlan)).isEqualTo(1);

        // 直接验证单计划未预期异常不会中断同批其余计划扫描。
        var repo = org.mockito.Mockito.mock(com.appnexus.platform.configuration.port.ScheduledTaskRepository.class);
        var snapshots = org.mockito.Mockito.mock(com.appnexus.platform.configuration.port.ScheduledInventorySnapshot.class);
        var service = ScheduledTaskManagement.create(repo, snapshots);
        var badKey = new com.appnexus.platform.configuration.port.ScheduledTaskRepository.Key(UUID.randomUUID(), UUID.randomUUID());
        var goodKey = new com.appnexus.platform.configuration.port.ScheduledTaskRepository.Key(UUID.randomUUID(), UUID.randomUUID());
        org.mockito.Mockito.when(repo.scanTransaction(org.mockito.ArgumentMatchers.eq(new UUID(0, 0)), org.mockito.ArgumentMatchers.any()))
            .thenReturn(List.of(badKey, goodKey));
        org.mockito.Mockito.when(repo.scanTransaction(org.mockito.ArgumentMatchers.eq(badKey.tenantId()), org.mockito.ArgumentMatchers.any()))
            .thenThrow(new IllegalStateException("simulated transient DB error"));
        org.mockito.Mockito.when(repo.scanTransaction(org.mockito.ArgumentMatchers.eq(goodKey.tenantId()), org.mockito.ArgumentMatchers.any()))
            .thenReturn(null);
        service.scan();
        org.mockito.Mockito.verify(repo).scanTransaction(org.mockito.ArgumentMatchers.eq(goodKey.tenantId()), org.mockito.ArgumentMatchers.any());
    }

    private UUID account(UUID actor) {
        var account = UUID.randomUUID();
        administration.createUser(actor, account, "schedule-" + account, "Schedule test", encoder.encode(UUID.randomUUID().toString()));
        return account;
    }

    private Session tenant(UUID actor) {
        var account = account(actor);
        var tenant = administration.createTenant(actor, UUID.randomUUID(), "Schedule test", account);
        return session(account, tenant.id());
    }

    private Session session(UUID account, UUID tenant) {
        return session(account, tenant, 0L);
    }

    private Session session(UUID account, UUID tenant, long credentialVersion) {
        return session(account, tenant, credentialVersion, 1L);
    }

    private Session session(UUID account, UUID tenant, long credentialVersion, long tenantVersion) {
        var member = tenant == null ? null : jdbc.queryForObject("""
            SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)
            """, String.class, tenant.toString(), account.toString());
        var session = sessionRepository.createSession();
        var security = SecurityContextHolder.createEmptyContext();
        security.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
            User.withUsername(account.toString()).password("").authorities("ACCOUNT").build(), null,
            List.of(new SimpleGrantedAuthority("ACCOUNT"))));
        session.setAttribute("SPRING_SECURITY_CONTEXT", security);
        session.setAttribute("appnexus.credentialVersion", credentialVersion);
        if (tenant != null) {
            session.setAttribute("appnexus.tenant", tenant.toString());
            session.setAttribute("appnexus.member", member);
            session.setAttribute("appnexus.tenantVersion", tenantVersion);
        }
        sessionRepository.save(session);
        var cookie = new Cookie("JSESSIONID", Base64.getEncoder().encodeToString(session.getId().getBytes(StandardCharsets.UTF_8)));
        return new Session(account, tenant, cookie);
    }

    private record Session(UUID account, UUID tenant, Cookie cookie) {}
}
