package com.appnexus.platform;

import com.appnexus.platform.security.IntegrationClients;
import com.appnexus.platform.persistence.configuration.partner.PartnerReferenceMapper;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

/** 真实 Token 端点验证服务主体、固定租户、权限版本、密钥轮换和接口面隔离。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
@AutoConfigureMockMvc
class IntegrationClientTest extends DatabaseTestSupport {
    @org.springframework.boot.test.web.server.LocalServerPort int port;

    /** 通过真实 Tomcat 和 OAuth 端点验证访问日志和合作方数据库审计的关联契约。 */
    @Test void correlatesOrdinaryAndPartnerHttpRequests() throws Exception {
        UUID tenant = tenant();
        dictionary(tenant, "TRACE_FIXTURE");
        var partner = clients.create(actor, tenant, "Trace test", Set.of("dictionaries:read"));
        try (var http = java.net.http.HttpClient.newHttpClient()) {
            var origin = java.net.URI.create("http://localhost:" + port);
            var ordinary = http.send(java.net.http.HttpRequest.newBuilder(origin.resolve("/api/tenants"))
                .header("X-Trace-Id", "forged").GET().build(),
                java.net.http.HttpResponse.BodyHandlers.discarding());
            assertThat(ordinary.statusCode()).isEqualTo(401);
            String ordinaryTrace = ordinary.headers().firstValue("X-Trace-Id").orElseThrow();
            assertThat(ordinaryTrace).matches("[a-f0-9]{32}");

            String basic = Base64.getEncoder().encodeToString((partner.client().id() + ":" + partner.secret())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            var tokenResponse = http.send(java.net.http.HttpRequest.newBuilder(origin.resolve("/oauth2/token"))
                .header("Authorization", "Basic " + basic)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(
                    "grant_type=client_credentials&scope=dictionaries%3Aread")).build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(tokenResponse.statusCode()).isEqualTo(200);
            String bearer = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(tokenResponse.body()).get("access_token").asString();
            var result = http.send(java.net.http.HttpRequest.newBuilder(origin.resolve("/v1/dictionaries/sample/items"))
                .header("Authorization", "Bearer " + bearer).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(200);
            String partnerTrace = result.headers().firstValue("X-Trace-Id").orElseThrow();
            assertThat(partnerTrace).matches("[a-f0-9]{32}").isNotEqualTo(ordinaryTrace);
            assertThat(result.body()).contains("TRACE_FIXTURE");
            assertThat(jdbc.queryForObject(
                "SELECT trace_id FROM integration_call_audit WHERE client_id=? AND status=200",
                String.class, partner.client().id())).isEqualTo(partnerTrace);
            mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0))
                    .param("tenantId",tenant.toString()).param("traceId",partnerTrace))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].actor").value(partner.client().id()))
                .andExpect(jsonPath("$.items[0].action").value("dictionaries.items:read"))
                .andExpect(jsonPath("$.items[0].status").value(200))
                .andExpect(jsonPath("$.items[0].responseTimeMs").isNumber());
            mvc.perform(get("/bff/platform/audits").with(authenticated(actor.toString(),0))
                    .param("tenantId",tenant().toString()).param("traceId",partnerTrace))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
            System.out.printf("OTEL_HTTP_EVIDENCE ordinary=%s partner=%s%n", ordinaryTrace, partnerTrace);
        }
    }

    @Autowired IntegrationClients clients;
    @Autowired PartnerReferenceMapper referenceMapper;
    @Autowired MyBatisPlatformAdministration administration;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired MockMvc mvc;
    private UUID actor;
    @BeforeEach void initialize(){administration.initializeAdministrator("admin-test");actor=UUID.fromString(jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class));}
    private UUID tenant(){UUID id=UUID.randomUUID();jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'Partner tenant')",id.toString());return id;}
    /** 统一目录和管理入口使用原权限，摘要无密钥，轮换校验授权版本。 */
    @Test void integrationClientProviderUsesExistingManagementBoundary() throws Exception {
        UUID tenant=tenant(), ordinary=UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'Client test','unused')",
                ordinary.toString(),"client-"+ordinary);
        var actorSession=authenticated(actor.toString(),0);
        var ordinarySession=authenticated(ordinary.toString(),0);
        String collection="/bff/platform/tenants/"+tenant+"/clients";
        String draft="{\"name\":\"Provider client\",\"scopes\":[\"dictionaries:read\"]}";
        mvc.perform(get("/bff/platform/business-objects").with(actorSession)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.descriptor.objectType == 'IntegrationClient')]").isNotEmpty());
        mvc.perform(get(collection).with(ordinarySession)).andExpect(status().isForbidden());
        mvc.perform(post(collection).with(ordinarySession).with(csrf()).contentType("application/json").content(draft))
                .andExpect(status().isForbidden());
        var fieldModel=new com.appnexus.platform.managementapi.administration.IntegrationClientDeclaration().fieldModel().orElseThrow();
        for(String table:List.of("integration_client","integration_client_audit","oauth2_registered_client")){
            var columns=fieldModel.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+"."))
                    .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
            assertThat(columns).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
        }
        mvc.perform(post(collection).with(actorSession).with(csrf()).contentType("application/json")
                .content(draft.replace("\"name\":","\"previousSecretHash\":\"invalid\",\"name\":")))
                .andExpect(status().isBadRequest());
        assertThat(clients.list(actor,tenant)).isEmpty();
        mvc.perform(post(collection).with(actorSession).with(csrf()).contentType("application/json").content(draft))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.secret").isNotEmpty());
        var client=clients.list(actor,tenant).getFirst();
        mvc.perform(get(collection).with(actorSession)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(client.id()))
                .andExpect(jsonPath("$[0].secret").doesNotExist())
                .andExpect(jsonPath("$[0].clientSecret").doesNotExist());
        String path="/bff/platform/clients/"+client.id();
        mvc.perform(put(path).with(actorSession).with(csrf()).contentType("application/json")
                .content("{\"version\":0,\"enabled\":true,\"scopes\":[\"dictionaries:read\"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.secret").doesNotExist());
        mvc.perform(post(path+"/secret-rotation").with(actorSession).with(csrf()).contentType("application/json")
                .content("{\"version\":0}")).andExpect(status().isConflict());
        mvc.perform(post(path+"/secret-rotation").with(actorSession).with(csrf()).contentType("application/json")
                .content("{\"version\":1}")).andExpect(status().isOk()).andExpect(jsonPath("$.client.version").value(2));
    }
    /** 专用服务 scope 只开放解析入口，Token 固定租户，不能访问人员配置或伪装任意账号。 */
    @Test void documentScopeOnlyAllowsResolution() throws Exception {
        var client=clients.create(actor,tenant(),"Document service",Set.of("business-object:resolve"));String bearer=token(client);
        mvc.perform(post("/api/business-objects/integration/resolutions").header("Authorization","Bearer "+bearer).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content("{\"objectType\":\"Unknown\",\"operationCode\":\"submit\",\"objectId\":\""+UUID.randomUUID()+"\",\"basisVersion\":0,\"facts\":{}}"))
          .andExpect(status().isNotFound());
        mvc.perform(get("/api/business-objects").header("Authorization","Bearer "+bearer)).andExpect(status().isUnauthorized());
        var other=clients.create(actor,tenant(),"Dictionary only",Set.of("dictionaries:read"));
        mvc.perform(post("/api/business-objects/integration/resolutions").header("Authorization","Bearer "+token(other)).contentType("application/json").content("{}")) .andExpect(status().isForbidden());
    }
    private String token(IntegrationClients.Created client)throws Exception{
        String body=mvc.perform(post("/oauth2/token").with(httpBasic(client.client().id(),client.secret()))
            .contentType("application/x-www-form-urlencoded").param("grant_type","client_credentials").param("scope",String.join(" ",client.client().scopes())))
            .andExpect(status().isOk()).andExpect(jsonPath("$.refresh_token").doesNotExist()).andReturn().getResponse().getContentAsString();
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(body).get("access_token").asString();
    }
    /** 同编码的 A/B 字典数据不能通过列表或计数泄漏；响应只含公开业务字段。 */
    @Test void clientCredentialsReadOnlyBoundTenantAndCannotUseOtherApiSurfaces()throws Exception{
        UUID a=tenant(),b=tenant();dictionary(a,"ALPHA");dictionary(b,"BETA");
        var client=clients.create(actor,a,"Partner",Set.of("dictionaries:read"));String token=token(client);
        String response=mvc.perform(get("/v1/dictionaries/sample/items").header("Authorization","Bearer "+token))
            .andExpect(status().isOk()).andExpect(header().exists("X-Trace-Id")).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].value").value("ALPHA")).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("BETA","tenantId","createdBy","password","authorityVersion");
        mvc.perform(get("/api/tenants").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/bff/platform/users").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/v1/dictionaries/sample/items").with(authenticated(actor.toString(),0))).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM integration_call_audit WHERE client_id=? AND status=200",Integer.class,client.client().id())).isEqualTo(1);
    }
    @Test void versionChangesAndDisabledTenantInvalidateExistingTokens()throws Exception{
        UUID tenant=tenant();var client=clients.create(actor,tenant,"Partner",Set.of("dictionaries:read"));String old=token(client);
        clients.update(actor,client.client().id(),0,false,Set.of("dictionaries:read"));
        mvc.perform(get("/v1/dictionaries/sample/items").header("Authorization","Bearer "+old)).andExpect(status().isUnauthorized());
        mvc.perform(post("/oauth2/token").with(httpBasic(client.client().id(),client.secret())).contentType("application/x-www-form-urlencoded").param("grant_type","client_credentials"))
            .andExpect(status().isBadRequest());
        clients.update(actor,client.client().id(),1,true,Set.of("dictionaries:read"));String current=token(client);
        jdbc.update("UPDATE platform_tenant SET enabled=FALSE WHERE id=UUID_TO_BIN(?)",tenant.toString());
        mvc.perform(get("/v1/dictionaries/sample/items").header("Authorization","Bearer "+current)).andExpect(status().isUnauthorized());
    }
    /** 打印代理只可访问专用领取/回执路径；固定租户来自 Token 策略，不能借 scope 进入人员管理 API。 */
    @Test void printAgentClientUsesOnlyDedicatedTenantBoundSurface()throws Exception{
        UUID tenant=tenant();
        var agent=clients.create(actor,tenant,"Print agent",Set.of("print-agent:operate"));
        String bearer=token(agent);
        mvc.perform(get("/api/printing/agent/identity").header("Authorization","Bearer "+bearer))
          .andExpect(status().isOk()).andExpect(jsonPath("$.tenantId").value(tenant.toString())).andExpect(jsonPath("$.tenantName").value("Partner tenant")).andExpect(jsonPath("$.clientId").value(agent.client().id()));
        mvc.perform(post("/api/printing/agent/claim").queryParam("site","default").queryParam("agent","test-agent")
                .header("Authorization","Bearer "+bearer).header("Idempotency-Key",UUID.randomUUID().toString()))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/printing/templates").header("Authorization","Bearer "+bearer))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/tenants").header("Authorization","Bearer "+bearer))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/printing/external/outputs").header("Authorization","Bearer "+bearer)
                .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
                .content("{\"sceneCode\":\"missing\",\"sourceId\":\"test\",\"data\":{},\"mode\":\"PREVIEW\",\"copies\":1}"))
            .andExpect(status().isForbidden());
        var external=clients.create(actor,tenant,"External print",Set.of("print:submit"));
        String externalToken=token(external);
        mvc.perform(post("/api/printing/external/outputs").header("Authorization","Bearer "+externalToken)
                .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json")
                .content("{\"sceneCode\":\"missing\",\"sourceId\":\"test\",\"data\":{},\"mode\":\"PREVIEW\",\"copies\":1}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRINT_SCENE_UNAVAILABLE"));
        mvc.perform(post("/api/printing/agent/claim").queryParam("site","default").queryParam("agent","test")
                .header("Authorization","Bearer "+externalToken).header("Idempotency-Key",UUID.randomUUID().toString()))
            .andExpect(status().isForbidden());
        var dictionary=clients.create(actor,tenant,"Dictionary client",Set.of("dictionaries:read"));
        mvc.perform(post("/api/printing/agent/claim").queryParam("site","default").queryParam("agent","test-agent")
                .header("Authorization","Bearer "+token(dictionary)).header("Idempotency-Key",UUID.randomUUID().toString()))
            .andExpect(status().isForbidden());
    }
    @Test void secretRotationAndAuthorityAreEnforced()throws Exception{
        UUID tenant=tenant();var client=clients.create(actor,tenant,"Partner",Set.of("dictionaries:read"));String old=token(client);
        var rotated=clients.rotate(actor,client.client().id(),0);
        assertThat(rotated.secret()).isNotEqualTo(client.secret());
        // 过渡期间两把密钥均能认证，旧 Token 仍因版本变化撤销；过期后只接受新密钥。
        token(client);token(rotated);
        jdbc.update("UPDATE integration_client SET previous_secret_until=CURRENT_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE id=?",client.client().id());
        mvc.perform(post("/oauth2/token").with(httpBasic(client.client().id(),client.secret())).contentType("application/x-www-form-urlencoded").param("grant_type","client_credentials"))
            .andExpect(status().isUnauthorized());
        token(rotated);
        mvc.perform(get("/v1/dictionaries/sample/items").header("Authorization","Bearer "+old)).andExpect(status().isUnauthorized());
        assertThatThrownBy(()->clients.create(UUID.randomUUID(),tenant,"Denied",Set.of("dictionaries:read"))).isInstanceOf(org.springframework.web.ErrorResponseException.class);
        assertThatThrownBy(()->clients.create(actor,tenant,"Invalid",Set.of("unknown:write"))).isInstanceOf(org.springframework.web.ErrorResponseException.class);
        assertThatThrownBy(()->clients.rotate(actor,client.client().id(),0)).isInstanceOf(org.springframework.web.ErrorResponseException.class);
        mvc.perform(post("/bff/platform/tenants/"+tenant+"/clients").with(authenticated(actor.toString(),0)).contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }
    private void dictionary(UUID tenant,String value){
        String dictionary=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO tenant_dictionary(id,tenant_id,code,name,created_by,updated_by) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'sample','Sample',UUID_TO_BIN(?),UUID_TO_BIN(?))",dictionary,tenant.toString(),actor.toString(),actor.toString());
        jdbc.update("INSERT INTO tenant_dictionary_item(id,tenant_id,dictionary_id,code,item_value,name,created_by,updated_by) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),'item',?,'Name',UUID_TO_BIN(?),UUID_TO_BIN(?))",UUID.randomUUID().toString(),tenant.toString(),dictionary,value,actor.toString(),actor.toString());
    }
    /** 真实写入重复同键只产生一次业务引用；参数变化、跨租户、无 scope 均拒绝。 */
    @Test void externalReferenceWritesAreIdempotentAndTenantScoped()throws Exception{
        var declaration = new com.appnexus.platform.partnerapi.administration.DictionaryItemReferenceDeclaration();
        var model = declaration.fieldModel().orElseThrow();
        assertThat(model.operations().keySet()).containsExactlyInAnyOrderElementsOf(
                declaration.descriptor().operations().stream().map(operation -> operation.operationCode()).toList());
        for (String table : List.of("integration_reference_request", "tenant_dictionary_item_reference")) {
            var actual = jdbc.queryForList("SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",
                    String.class, table);
            assertThat(actual).isNotEmpty();
            var declared = model.fields().values().stream().map(field -> field.source())
                    .filter(source -> source.startsWith(table + "."))
                    .map(source -> source.substring(table.length() + 1, source.indexOf('，'))).toList();
            assertThat(declared).containsExactlyInAnyOrderElementsOf(actual);
        }
        UUID tenant=tenant();dictionary(tenant,"ALPHA");
        var client=clients.create(actor,tenant,"Writer",Set.of("dictionaries:read","dictionary-references:write"));String bearer=token(client);
        String body="{\"dictionaryCode\":\"sample\",\"itemValue\":\"ALPHA\",\"referenceKey\":\"order-42\"}";
        String key="reference-request-"+UUID.randomUUID();
        String forged=body.substring(0,body.length()-1)+",\"tenantId\":\""+tenant+"\"}";
        mvc.perform(post("/v1/dictionary-item-references").header("Authorization","Bearer "+bearer)
                .header("Idempotency-Key",key).contentType("application/json").content(forged))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM integration_reference_request WHERE client_id=? AND idempotency_key=?",
                Integer.class,client.client().id(),key)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_dictionary_item_reference WHERE consumer=?",
                Integer.class,client.client().id())).isZero();
        var first=mvc.perform(post("/v1/dictionary-item-references").header("Authorization","Bearer "+bearer).header("Idempotency-Key",key).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andReturn().getResponse();
        String response=first.getContentAsString();
        String location=first.getHeader("Location");
        mvc.perform(get(location).header("Authorization","Bearer "+bearer))
            .andExpect(status().isOk()).andExpect(content().json(response)).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$.referenceKey").value("order-42")).andExpect(jsonPath("$.id").exists());
        String referenceId=location.substring(location.lastIndexOf('/')+1);
        assertThatThrownBy(() -> referenceMapper.findReference(referenceId,client.client().id(),tenant.toString()))
            .hasRootCauseMessage("SCOPED_WRITE_PLAN_REQUIRED");
        String sameTenant=token(clients.create(actor,tenant,"Same tenant",Set.of("dictionary-references:write")));
        mvc.perform(get(location).header("Authorization","Bearer "+sameTenant)).andExpect(status().isNotFound());
        String reader=token(clients.create(actor,tenant,"Dictionary reader",Set.of("dictionaries:read")));
        mvc.perform(get(location).header("Authorization","Bearer "+reader)).andExpect(status().isForbidden());
        mvc.perform(post("/v1/dictionary-item-references").header("Authorization","Bearer "+reader)
            .header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/v1/dictionary-item-references").header("Authorization","Bearer "+bearer).header("Idempotency-Key",key).contentType("application/json").content(body))
            .andExpect(status().isCreated()).andExpect(content().json(response));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_dictionary_item_reference WHERE consumer=?",Integer.class,client.client().id())).isEqualTo(1);
        mvc.perform(post("/v1/dictionary-item-references").header("Authorization","Bearer "+bearer).header("Idempotency-Key",key).contentType("application/json").content(body.replace("order-42","order-43")))
            .andExpect(status().isConflict());
        var other=clients.create(actor,tenant(),"Other",Set.of("dictionary-references:write"));String otherBearer=token(other);
        mvc.perform(get(first.getHeader("Location")).header("Authorization","Bearer "+otherBearer)).andExpect(status().isNotFound());
        mvc.perform(post("/v1/dictionary-item-references").header("Authorization","Bearer "+otherBearer).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM integration_reference_request WHERE client_id=?",Integer.class,other.client().id())).isZero();
    }
    /** 固定客户端行锁使同一幂等键并发请求返回相同结果，不能重复登记或覆盖参数。 */
    @Test void concurrentReferenceRetriesHaveOneBusinessEffect()throws Exception{
        UUID tenant=tenant();dictionary(tenant,"ALPHA");
        var client=clients.create(actor,tenant,"Writer",Set.of("dictionary-references:write"));String bearer=token(client),key="concurrent-key-"+UUID.randomUUID();
        var body="{\"dictionaryCode\":\"sample\",\"itemValue\":\"ALPHA\",\"referenceKey\":\"concurrent-order\"}";
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var gate=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<String> call=()->{gate.await();return mvc.perform(post("/v1/dictionary-item-references").header("Authorization","Bearer "+bearer).header("Idempotency-Key",key).contentType("application/json").content(body)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();};
            var first=pool.submit(call);var second=pool.submit(call);gate.countDown();assertThat(first.get()).isEqualTo(second.get());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_dictionary_item_reference WHERE consumer=?",Integer.class,client.client().id())).isEqualTo(1);
    }
}
