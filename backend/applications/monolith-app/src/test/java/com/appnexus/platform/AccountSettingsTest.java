package com.appnexus.platform;
import com.appnexus.platform.audit.port.SecurityLogRepository;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.appnexus.platform.identity.port.AccountRepository;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 真实数据库与共享会话环境下的自助资料及改密验收，不使用内存数据库替代事务语义。 */
@SpringBootTest(properties = "app.public-url=http://localhost:18080")
@ActiveProfiles("local")
@AutoConfigureMockMvc
class AccountSettingsTest extends DatabaseTestSupport {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired AccountRepository accounts;
    @Autowired com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration platform;
    private static final String OLD = "integration-original-password";
    private static final String NEXT = "integration-updated-password";

    /** 为每个测试创建独立账号，避免改密和限流污染其他登录测试。 */
    private String account() {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,?,?)",
            id, "self-" + id, "原显示名称", encoder.encode(OLD));
        return id;
    }
    @Test void profileRejectsAnonymousAndDoesNotLeakCredentials() throws Exception {
        mvc.perform(get("/bff/account")).andExpect(status().isUnauthorized());
        String id = account();
        mvc.perform(get("/bff/account").with(authenticated(id, 0L)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("原显示名称"))
            .andExpect(jsonPath("$.passwordHash").doesNotExist()).andExpect(header().string("Cache-Control","no-store"));
    }
    @Test void profileChangesOnlyDisplayNameAndRequiresCsrf() throws Exception {
        String id = account();
        mvc.perform(patch("/bff/account").with(authenticated(id, 0L))
            .contentType("application/json").content("{\"displayName\":\"新名称\"}")).andExpect(status().isForbidden());
        mvc.perform(patch("/bff/account").with(authenticated(id, 0L)).with(csrf())
            .contentType("application/json").content("{\"displayName\":\"  新名称  \"}")).andExpect(status().isNoContent());
        var account = accounts.findById(UUID.fromString(id)).orElseThrow();
        assertThat(account.displayName()).isEqualTo("新名称");
        assertThat(account.version()).isZero();
        assertThat(encoder.matches(OLD, account.passwordHash())).isTrue();
    }
    @Test void profileUpdatesContactsAndClearsOnlyChangedVerificationState() throws Exception {
        String id = account();
        jdbc.update("UPDATE identity_account SET email='old@example.com',email_verified=TRUE,phone_number='+8613800000000',phone_verified=TRUE WHERE id=UUID_TO_BIN(?)",id);
        mvc.perform(patch("/bff/account").with(authenticated(id,0L)).with(csrf())
            .contentType("application/json").content("{\"displayName\":\"联系人\",\"email\":\"New@Example.COM\",\"phoneNumber\":\"+8613800000000\"}"))
            .andExpect(status().isNoContent());
        mvc.perform(get("/bff/account").with(authenticated(id,0L)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value("new@example.com"))
            .andExpect(jsonPath("$.emailVerified").value(false))
            .andExpect(jsonPath("$.phoneVerified").value(true));
    }
    @Test void profileNameFailureCarriesOnlyThePublicLimit() throws Exception {
        String id = account();
        mvc.perform(patch("/bff/account").with(authenticated(id,0L)).with(csrf())
            .contentType("application/json").content("{\"displayName\":\"\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_DISPLAY_NAME"))
            .andExpect(jsonPath("$.params.maxLength").value(100));
    }

    @Test void profileRejectsInvalidContacts() throws Exception {
        String id = account();
        mvc.perform(patch("/bff/account").with(authenticated(id,0L)).with(csrf())
            .contentType("application/json").content("{\"displayName\":\"名称\",\"email\":\"invalid\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EMAIL"));
        mvc.perform(patch("/bff/account").with(authenticated(id,0L)).with(csrf())
            .contentType("application/json").content("{\"displayName\":\"名称\",\"phoneNumber\":\"13800000000\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PHONE"));
    }
    @Test void profileRejectsDuplicateContactWithoutIdentifyingOwner() throws Exception {
        String id = account(); String other = account();
        jdbc.update("UPDATE identity_account SET email='used@example.com' WHERE id=UUID_TO_BIN(?)",other);
        mvc.perform(patch("/bff/account").with(authenticated(id,0L)).with(csrf())
            .contentType("application/json").content("{\"displayName\":\"名称\",\"email\":\"used@example.com\"}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTACT_ALREADY_USED"))
            .andExpect(jsonPath("$.detail").value("邮箱或手机号已被其他账号使用"));
    }
    @Test void wrongPasswordAndWeakPasswordDoNotChangeCredentials() throws Exception {
        String id = account();
        mvc.perform(post("/bff/account/password").with(authenticated(id, 0L)).with(csrf())
            .contentType("application/json").content("{\"currentPassword\":\"wrong\",\"newPassword\":\"" + NEXT + "\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INVALID"));
        mvc.perform(post("/bff/account/password").with(authenticated(id, 0L)).with(csrf())
            .contentType("application/json").content("{\"currentPassword\":\"" + OLD + "\",\"newPassword\":\"short\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PASSWORD_POLICY"));
        assertThat(accounts.findById(UUID.fromString(id)).orElseThrow().version()).isZero();
    }
    @Test void changingPasswordRevokesOldSessionsAndAuthorizations() throws Exception {
        String id = account();
        jdbc.update("INSERT INTO oauth2_authorization(id,registered_client_id,principal_name,authorization_grant_type) VALUES(?,?,?,?)",
            UUID.randomUUID().toString(), "appnexus-bff", id, "authorization_code");
        mvc.perform(post("/bff/account/password").with(authenticated(id, 0L)).with(csrf())
            .contentType("application/json").content("{\"currentPassword\":\"" + OLD + "\",\"newPassword\":\"" + NEXT + "\"}"))
            .andExpect(status().isNoContent());
        var account = accounts.findById(UUID.fromString(id)).orElseThrow();
        assertThat(account.version()).isEqualTo(1);
        assertThat(encoder.matches(NEXT, account.passwordHash())).isTrue();
        assertThat(encoder.matches(OLD, account.passwordHash())).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM oauth2_authorization WHERE principal_name=?",Integer.class,id)).isZero();
        mvc.perform(get("/bff/session").with(authenticated(id, 0L)))
            .andExpect(status().isUnauthorized());
        assertThat(accounts.changePassword(UUID.fromString(id), 0, encoder.encode("concurrent-password"))).isFalse();
    }

    /** 本人查询必须带账号隔离条件，客户端追加 accountId 不得扩大范围。 */
    @Test void securityLogsAreIsolatedAndPaginated() throws Exception {
        String id = account(); String other = account();
        logs.append(UUID.fromString(id), com.appnexus.platform.audit.SecurityLog.Action.LOGIN);
        logs.append(UUID.fromString(other), com.appnexus.platform.audit.SecurityLog.Action.LOGOUT);
        mvc.perform(get("/bff/account/security-logs").with(authenticated(id, 0))
                .param("size","1").param("accountId",other))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].action").value("LOGIN"))
            .andExpect(jsonPath("$.items[0].accountId").doesNotExist())
            .andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/bff/account/security-logs").with(authenticated(id,0)).param("size","51"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/bff/account/security-logs")).andExpect(status().isUnauthorized());
    }
    @Autowired com.appnexus.platform.audit.port.SecurityLogRepository logs;

    /** 真实平台授权、版本并发、发布、在线输出与回滚共用同一事务存储。 */
    @Test
    @org.springframework.transaction.annotation.Transactional
    void publishedErrorMessagesAppearInAccountResponsesAndCanRollBack() throws Exception {
        platform.initializeAdministrator("admin-test");
        String admin = jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class);
        String user = account();
        var administrator = authenticated(admin, 0L);
        String endpoint = "/bff/platform/error-messages";
        var model=new com.appnexus.platform.managementapi.administration.ErrorMessageDeclaration().fieldModel().orElseThrow();
        for(String table:java.util.List.of("platform_error_message","platform_error_message_revision")){
            var actual=model.fields().values().stream().map(field->field.source()).filter(source->source.startsWith(table+"."))
                    .map(source->source.substring(table.length()+1,source.indexOf('，'))).collect(java.util.stream.Collectors.toSet());
            org.assertj.core.api.Assertions.assertThat(actual).containsExactlyInAnyOrderElementsOf(jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",String.class,table));
        }
        mvc.perform(put(endpoint+"/AUTHENTICATION_REQUIRED/draft").with(administrator).with(csrf()).contentType("application/json")
                .content("{\"version\":0,\"templates\":{\"zh\":\"草稿\",\"en\":\"draft\",\"actor\":\"无权\"}}")).andExpect(status().isBadRequest());
        String message = endpoint + "/INVALID_DISPLAY_NAME";

        var member = authenticated(user, 0L);

        mvc.perform(get(endpoint).with(member)).andExpect(status().isForbidden());
        mvc.perform(get(endpoint).with(administrator)).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.code == 'INVALID_DISPLAY_NAME')].statuses[0]").value(org.hamcrest.Matchers.hasItem(400)))
            .andExpect(jsonPath("$[?(@.code == 'HTTP_ACCESS_DENIED')].modules[0]").value(org.hamcrest.Matchers.hasItem("monolith-app")));
        mvc.perform(post(message + "/preview").with(administrator).with(csrf()).contentType("application/json")
            .content("""
                {"zh":"缺参数","en":"No parameter"}
                """)).andExpect(status().isBadRequest());

        mvc.perform(get(endpoint).with(administrator).param("summary","true")).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.code == 'AUTHENTICATION_REQUIRED')].draft.version").value(org.hamcrest.Matchers.hasItem(0)));

        String authenticationMessage = endpoint + "/AUTHENTICATION_REQUIRED";
        mvc.perform(put(authenticationMessage + "/draft").with(administrator).with(csrf())
            .contentType("application/json")
            .content("""
                {"version":0,"templates":{"zh":"请先登录","en":"Please sign in"}}
                """)).andExpect(status().isOk());
        mvc.perform(post(authenticationMessage + "/publish").with(administrator).with(csrf())
            .param("version","1")).andExpect(status().isNoContent());
        mvc.perform(get("/bff/account")).andExpect(status().isUnauthorized())
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
            .andExpect(jsonPath("$.messages.en").value("Please sign in"))
            .andExpect(jsonPath("$.params").doesNotExist());
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        String emailMessage = endpoint + "/INVALID_EMAIL";
        for (int version : new int[]{0, 2}) {
            String zh = version == 0 ? "请检查邮箱" : "请更正邮箱地址";
            String en = version == 0 ? "Check your email" : "Correct the email address";
            var text = new com.appnexus.platform.configuration.ErrorMessageManagement.Templates(zh, en);
            var draft = new com.appnexus.platform.configuration.ErrorMessageManagement.Draft(version, text);
            mvc.perform(post(emailMessage + "/preview").with(administrator).with(csrf()).contentType("application/json")
                .content(mapper.writeValueAsString(text))).andExpect(status().isOk()).andExpect(jsonPath("$.en").value(en));
            mvc.perform(put(emailMessage + "/draft").with(administrator).with(csrf()).contentType("application/json")
                .content(mapper.writeValueAsString(draft))).andExpect(status().isOk());
            mvc.perform(post(emailMessage + "/publish").with(administrator).with(csrf())
                .param("version",Integer.toString(version + 1))).andExpect(status().isNoContent());
            mvc.perform(patch("/bff/account").with(member).with(csrf()).contentType("application/json")
                .content("{\"displayName\":\"名称\",\"email\":\"invalid\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EMAIL")).andExpect(jsonPath("$.messages.en").value(en))
                .andExpect(jsonPath("$.params").doesNotExist());
        }
        mvc.perform(post(emailMessage + "/rollback").with(administrator).with(csrf()).contentType("application/json")
            .content("{\"version\":4,\"revision\":2}")).andExpect(status().isNoContent());
        mvc.perform(patch("/bff/account").with(member).with(csrf()).contentType("application/json")
            .content("{\"displayName\":\"名称\",\"email\":\"invalid\"}")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messages.zh").value("请检查邮箱"));

        var first = new com.appnexus.platform.configuration.ErrorMessageManagement.Templates("名称上限 {maxLength}", "Name limit {maxLength}");
        var second = new com.appnexus.platform.configuration.ErrorMessageManagement.Templates("最多 {maxLength}", "Up to {maxLength}");
        for (int version : new int[] {0, 2}) {
            var text = version == 0 ? first : second;
            var draft = new com.appnexus.platform.configuration.ErrorMessageManagement.Draft(version, text);
            mvc.perform(put(message + "/draft").with(administrator).with(csrf()).contentType("application/json")
                .content(mapper.writeValueAsString(draft))).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(version + 1));
            mvc.perform(post(message + "/publish").with(administrator).with(csrf()).param("version",Integer.toString(version)))
                .andExpect(status().isConflict());
            mvc.perform(post(message + "/publish").with(administrator).with(csrf()).param("version",Integer.toString(version + 1)))
                .andExpect(status().isNoContent());
        }
        mvc.perform(patch("/bff/account").with(member).with(csrf()).contentType("application/json")
            .content("{\"displayName\":\"\"}")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messages.en").value(second.en()))
            .andExpect(jsonPath("$.params.maxLength").value(100));
        mvc.perform(post(message + "/rollback").with(administrator).with(csrf()).contentType("application/json")
            .content("{\"version\":4,\"revision\":2}")).andExpect(status().isNoContent());
        mvc.perform(patch("/bff/account").with(member).with(csrf()).contentType("application/json")
            .content("{\"displayName\":\"\"}")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.messages.zh").value(first.zh()));
        mvc.perform(get(endpoint).with(administrator).param("summary","true").param("code","INVALID_DISPLAY_NAME"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].publishedVersion").value(5))
            .andExpect(jsonPath("$[0].history").isEmpty());
        mvc.perform(get(endpoint).with(administrator).param("code","INVALID_DISPLAY_NAME"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].history[0].version").value(5))
            .andExpect(jsonPath("$[1]").doesNotExist());
    }
}
