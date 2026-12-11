package com.appnexus.platform;

import com.appnexus.platform.configuration.TenantParameters;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 参数默认值、租户隔离、受权维护及并发版本在真实数据库上验证。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
class TenantParameterTest extends DatabaseTestSupport {
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired TenantParameters parameters;
    @Autowired com.appnexus.platform.audit.port.AuditRecords auditRecords;
    @Autowired MyBatisPlatformAdministration administration;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    private UUID actor;
    @BeforeEach void initialize(){administration.initializeAdministrator("admin-test");actor=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));}
    private UUID account(){UUID id=UUID.randomUUID();administration.createUser(actor,id,"parameter-"+id,"Parameter account",encoder.encode("parameter-password-2026"));return id;}
    private VerifiedTenantContext context(){UUID account=account();var tenant=administration.createTenant(actor,UUID.randomUUID(),"Parameter tenant",account);String member=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",String.class,tenant.id().toString(),account.toString());return new VerifiedTenantContext(account,tenant.id(),UUID.fromString(member),1);}
    @Test void defaultsVersionAndTenantBoundariesArePreserved(){
        var a=context();var b=context();assertThat(parameters.list(a)).allMatch(value->value.version()==-1);
        var saved=parameters.save(a,"display.time-zone","UTC",-1);assertThat(saved.version()).isZero();
        assertThat(parameters.list(b).stream().filter(value->value.key().equals("display.time-zone")).findFirst().orElseThrow().value()).isEqualTo("Asia/Shanghai");
        assertThatThrownBy(()->parameters.save(a,"display.time-zone","Asia/Tokyo",-1)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(409);
            assertThat(error).hasMessage("PARAMETER_CHANGED");
        });
        assertThat(parameters.save(a,"display.time-zone","Asia/Tokyo",0).version()).isEqualTo(1);
        assertThatThrownBy(()->parameters.save(a,"display.time-zone","invalid-zone",1)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(400);
            assertThat(error).hasMessage("INVALID_PARAMETER");
        });
        assertThatThrownBy(()->parameters.save(a,"security.secret","forbidden",-1)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(400);
            assertThat(error).hasMessage("INVALID_PARAMETER");
        });
        assertThatThrownBy(()->parameters.save(a,"display.page-size","101",-1)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(400);
            assertThat(error).hasMessage("INVALID_PARAMETER");
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_parameter_audit WHERE tenant_id=UUID_TO_BIN(?)",Integer.class,a.tenantId().toString())).isEqualTo(2);
    }
    /** 地图公开配置只在本租户可见；外部代理地址和安全密钥参数不在白名单。 */
    @Test void mapParametersRemainTenantScoped(){
        var a=context();var b=context();
        parameters.save(a,"map.amap-service-host","/api/maps/_AMapService",-1);
        assertThat(parameters.list(b).stream().filter(value->value.key().equals("map.amap-service-host")).findFirst().orElseThrow().value()).isEqualTo("/api/maps/_AMapService");
        assertThatThrownBy(()->parameters.save(a,"map.amap-service-host","https://example.com",0)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(400);
            assertThat(error).hasMessage("INVALID_PARAMETER");
        });
        assertThatThrownBy(()->parameters.save(a,"map.amap-key","invalid",-1)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(400);
            assertThat(error).hasMessage("INVALID_PARAMETER");
        });
        assertThatThrownBy(()->parameters.save(a,"map.security-secret","forbidden",-1)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(400);
            assertThat(error).hasMessage("INVALID_PARAMETER");
        });
    }
    /** 真实过滤器链验证匿名及普通成员不能消耗地图代理；有仓库权限的成员得到受控缺配置提示。 */
    @Test void proxyRequiresSessionTenantAndWarehousePermission() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/maps/_AMapService/configuration")).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        var owner=context();UUID ordinary=account();administration.addMember(actor,owner.tenantId(),ordinary);
        UUID member=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",String.class,owner.tenantId().toString(),ordinary.toString()));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/maps/_AMapService/configuration").cookie(proxySession(ordinary,owner.tenantId(),member))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/maps/_AMapService/configuration").cookie(proxySession(owner.accountId(),owner.tenantId(),owner.memberId()))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable());
    }
    /** 真正修改租户参数后，验证请求追踪、操作者、响应耗时，以及相邻租户和普通成员的边界。 */
    @Test void parameterAuditTraceQueryRespectsTenantAndPermission() throws Exception {
        var owner = context();
        var foreign = context();
        UUID ordinary = account();
        administration.addMember(actor,owner.tenantId(),ordinary);
        UUID member=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",String.class,owner.tenantId().toString(),ordinary.toString()));
        var ownerCookie = proxySession(owner.accountId(),owner.tenantId(),owner.memberId());
        var model=new com.appnexus.platform.appapi.configuration.TenantParameterDeclaration().fieldModel().orElseThrow();
        for(String table:java.util.List.of("tenant_parameter","tenant_parameter_audit")){
            var fields=model.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+"."))
                    .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
            assertThat(fields).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
        }
        mvc.perform(put("/api/configuration/parameters/display.time-zone").cookie(ownerCookie)
                .header("X-Tenant-Context-Version","1").with(csrf()).contentType("application/json")
                .content("{\"version\":-1,\"value\":\"UTC\",\"tenantId\":\"x\"}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/configuration/parameters").cookie(ownerCookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].description").exists()).andExpect(jsonPath("$[0].tenantId").doesNotExist());
        String trace = mvc.perform(put("/api/configuration/parameters/display.time-zone").cookie(ownerCookie)
            .with(csrf()).contentType("application/json").content("{\"value\":\"UTC\",\"version\":-1}"))
            .andExpect(status().isOk()).andReturn().getResponse().getHeader("X-Trace-Id");
        assertThat(trace).matches("[a-f0-9]{32}");
        mvc.perform(get("/api/audits").cookie(ownerCookie).param("traceId",trace.toUpperCase(Locale.ROOT))
            .param("tenantId",foreign.tenantId().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].actor").value(owner.accountId().toString()))
            .andExpect(jsonPath("$.items[0].action").value("PARAMETER_UPDATED"))
            .andExpect(jsonPath("$.items[0].outcome").value("COMMITTED"))
            .andExpect(jsonPath("$.items[0].status").value(200))
            .andExpect(jsonPath("$.items[0].responseTimeMs").isNumber());
        String requestKey = jdbc.queryForObject(
            "SELECT BIN_TO_UUID(request_key) FROM tenant_parameter_audit WHERE trace_id=?",String.class,trace);
        var attempt = new com.appnexus.platform.audit.AuditRequestContext.Attempt(
            "TenantParameter.save",owner.accountId(),owner.tenantId());
        auditRecords.appendFailure(new com.appnexus.platform.audit.AuditRequestContext.Failure(
            requestKey,trace,attempt,"EXECUTION_EXCEPTION","HTTP_SYSTEM_FAILURE",500,1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM request_failure_audit WHERE trace_id=?",Integer.class,trace)).isZero();
        mvc.perform(get("/api/audits").cookie(proxySession(foreign.accountId(),foreign.tenantId(),foreign.memberId()))
            .param("traceId",trace).param("tenantId",owner.tenantId().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
            .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(get("/api/audits").cookie(proxySession(ordinary,owner.tenantId(),member)).param("traceId",trace))
            .andExpect(status().isForbidden());
        mvc.perform(get("/bff/platform/audits").cookie(ownerCookie).param("traceId",trace))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/audits").param("traceId",trace)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/audits").cookie(ownerCookie).param("traceId",trace.substring(0,31)))
            .andExpect(status().isBadRequest());
    }

    /** 失败按实际拒绝或回滚结果写入，并独立验证追踪检索、租户及平台边界。 */
    @Test void auditedFailuresAreDistinctAndPermissionScoped() throws Exception {
        var owner = context();
        var foreign = context();
        UUID deniedActor = account();
        administration.addMember(actor,owner.tenantId(),deniedActor);
        UUID deniedMember = UUID.fromString(jdbc.queryForObject(
            "SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
            String.class,owner.tenantId().toString(),deniedActor.toString()));
        var ownerCookie = proxySession(owner.accountId(),owner.tenantId(),owner.memberId());
        var deniedCookie = proxySession(deniedActor,owner.tenantId(),deniedMember);
        var foreignCookie = proxySession(foreign.accountId(),foreign.tenantId(),foreign.memberId());
        String path = "/api/configuration/parameters/display.time-zone";

        String denied = mvc.perform(put(path).cookie(deniedCookie).with(csrf()).contentType("application/json")
            .content("{\"value\":\"UTC\",\"version\":-1}")).andExpect(status().isForbidden())
            .andReturn().getResponse().getHeader("X-Trace-Id");
        assertFailure(ownerCookie, denied, deniedActor, "PERMISSION_DENIED", "OPERATION_NOT_AUTHORIZED", 403);

        String rejected = mvc.perform(put(path).cookie(ownerCookie).with(csrf()).contentType("application/json")
            .content("{\"value\":\"invalid-zone\",\"version\":-1}")).andExpect(status().isBadRequest())
            .andReturn().getResponse().getHeader("X-Trace-Id");
        assertFailure(ownerCookie, rejected, owner.accountId(), "BUSINESS_FAILURE", "INVALID_PARAMETER", 400);

        // 临时约束仅拒绝当前夹具租户审计写入，参数数据必须随原事务回滚。
        jdbc.execute("ALTER TABLE tenant_parameter_audit ADD CONSTRAINT qa_parameter_audit_rollback CHECK "
            + "(tenant_id <> X'" + owner.tenantId().toString().replace("-", "") + "')");
        String failed;
        try (var client = java.net.http.HttpClient.newHttpClient()) {
            String origin = "http://localhost:" + port;
            String session = ownerCookie.getName() + "=" + ownerCookie.getValue();
            var csrfResponse = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(origin + "/bff/csrf"))
                .header("Cookie",session).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(csrfResponse.statusCode()).isEqualTo(200);
            var token = tools.jackson.databind.json.JsonMapper.builder().build().readTree(csrfResponse.body());
            var result = client.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(origin + path))
                .header("Cookie",session).header(token.get("headerName").asString(),token.get("token").asString())
                .header("Content-Type","application/json")
                .PUT(java.net.http.HttpRequest.BodyPublishers.ofString("{\"value\":\"UTC\",\"version\":-1}")).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(500);
            assertThat(result.body()).doesNotContain("qa_parameter_audit_rollback");
            failed = result.headers().firstValue("X-Trace-Id").orElseThrow();
        } finally {
            jdbc.execute("ALTER TABLE tenant_parameter_audit DROP CHECK qa_parameter_audit_rollback");
        }
        assertFailure(ownerCookie, failed, owner.accountId(), "EXECUTION_EXCEPTION", "HTTP_SYSTEM_FAILURE", 500);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_parameter WHERE tenant_id=UUID_TO_BIN(?) "
            + "AND parameter_key='display.time-zone'",Integer.class,owner.tenantId().toString())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_parameter_audit WHERE trace_id=?",Integer.class,failed)).isZero();
        for (String trace : List.of(denied,rejected,failed)) {
            mvc.perform(get("/api/audits").cookie(foreignCookie).param("traceId",trace)
                .param("tenantId",owner.tenantId().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
            mvc.perform(get("/api/audits").cookie(deniedCookie).param("traceId",trace)).andExpect(status().isForbidden());
            mvc.perform(get("/bff/platform/audits").cookie(ownerCookie).param("traceId",trace)).andExpect(status().isForbidden());
            mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0)).param("traceId",trace))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
            mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0))
                .param("tenantId",owner.tenantId().toString()).param("traceId",trace))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
        }
    }

    private void assertFailure(jakarta.servlet.http.Cookie cookie, String trace, UUID actor,
            String outcome, String reasonCode, int responseStatus) throws Exception {
        assertThat(trace).matches("[a-f0-9]{32}");
        mvc.perform(get("/api/audits").cookie(cookie).param("traceId",trace))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].source").value("failure"))
            .andExpect(jsonPath("$.items[0].actor").value(actor.toString()))
            .andExpect(jsonPath("$.items[0].action").value("TenantParameter.save"))
            .andExpect(jsonPath("$.items[0].outcome").value(outcome))
            .andExpect(jsonPath("$.items[0].reasonCode").value(reasonCode))
            .andExpect(jsonPath("$.items[0].status").value(responseStatus))
            .andExpect(jsonPath("$.items[0].responseTimeMs").isNumber())
            .andExpect(jsonPath("$.items[0].target").doesNotExist());
    }

    /** 测试会话仍走真实成员和权限验证，不用请求头指定租户身份。 */
    private jakarta.servlet.http.Cookie proxySession(UUID account,UUID tenant,UUID member){
        var value=sessionRepository.createSession();var security=org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
        security.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(org.springframework.security.core.userdetails.User.withUsername(account.toString()).password("").authorities("ACCOUNT").build(),null,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ACCOUNT"))));
        value.setAttribute("SPRING_SECURITY_CONTEXT",security);value.setAttribute("appnexus.credentialVersion",0L);value.setAttribute("appnexus.tenant",tenant.toString());value.setAttribute("appnexus.member",member.toString());value.setAttribute("appnexus.tenantVersion",1L);sessionRepository.save(value);
        return new jakarta.servlet.http.Cookie("JSESSIONID",Base64.getEncoder().encodeToString(value.getId().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    @Test void ordinaryMemberCannotMaintainAndInactiveContextIsRejected(){
        var owner=context();UUID account=account();administration.addMember(actor,owner.tenantId(),account);
        UUID member=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",String.class,owner.tenantId().toString(),account.toString()));
        var ordinary=new VerifiedTenantContext(account,owner.tenantId(),member,1);
        assertThat(parameters.list(ordinary)).hasSize(5);
        assertThatThrownBy(()->parameters.save(ordinary,"display.currency","USD",-1)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(403);
            assertThat(error).hasMessage("PARAMETER_MANAGEMENT_DENIED");
        });
        assertThatThrownBy(()->parameters.list(new VerifiedTenantContext(account,UUID.randomUUID(),member,1))).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(403);
            assertThat(error).hasMessage("TENANT_UNAVAILABLE");
        });
        administration.setTenantEnabled(actor,owner.tenantId(),false);
        assertThatThrownBy(()->parameters.list(owner)).isInstanceOfSatisfying(com.appnexus.platform.configuration.TenantParameters.Rejection.class, error -> {
            assertThat(error.status()).isEqualTo(403);
            assertThat(error).hasMessage("TENANT_UNAVAILABLE");
        });
    }
}
