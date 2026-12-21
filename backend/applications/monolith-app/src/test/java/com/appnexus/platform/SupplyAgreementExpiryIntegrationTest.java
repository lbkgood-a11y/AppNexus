package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.appnexus.contracts.businessobject.BusinessObjects.Binding;
import com.appnexus.contracts.businessobject.BusinessObjects.Condition;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.workflow.WorkflowContext;
import com.appnexus.platform.businessobject.BusinessObjectManagement;
import com.appnexus.workflow.application.WorkflowRuntime;
import com.appnexus.workflow.core.WorkflowModel;
import com.appnexus.workflow.core.WorkflowModel.Completion;
import com.appnexus.workflow.core.WorkflowModel.Edge;
import com.appnexus.workflow.core.WorkflowModel.Kind;
import com.appnexus.workflow.core.WorkflowModel.Mode;
import com.appnexus.workflow.core.WorkflowModel.Node;
import com.appnexus.workflow.core.WorkflowModel.Person;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import com.appnexus.supplychain.agreement.api.agreement.ExpireAgreementsUseCase;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * 真实数据库与工作流装配下验证协议到期定时任务的租户时区边界、在途变更保留、
 * SUBMITTED 跳过、幂等重复扫描，以及过期协议通过变更审批续期恢复生效。
 */
@SpringBootTest(properties = {"app.workflow.engine.enabled=true", "app.workflow.worker.enabled=true"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class SupplyAgreementExpiryIntegrationTest extends WorkflowDatabaseTestSupport {
    private static final String API = "/api/supply-agreements";
    private static final String TYPE = "SupplyAgreement";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MyBatisPlatformAdministration administration;
    @Autowired BusinessObjectManagement bindings;
    @Autowired WorkflowRuntime workflow;
    @Autowired ExpireAgreementsUseCase expireUseCase;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void expiryRespectsTenantTimezonePreservesWorkingChangeIsIdempotentAndSupportsRenewal() throws Exception {
        Instant dbNow = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", Timestamp.class).toInstant();
        // 选择真实 IANA 时区，确保任何执行时刻都能稳定构造“领先日”与“滞后日”边界。
        String zoneAhead = "Pacific/Kiritimati"; // UTC+14
        String zoneBehind = "Etc/GMT+12";        // UTC-12
        LocalDate aheadToday = LocalDate.ofInstant(dbNow, ZoneId.of(zoneAhead));
        LocalDate behindToday = LocalDate.ofInstant(dbNow, ZoneId.of(zoneBehind));
        assertThat(aheadToday).isAfter(behindToday);

        var aheadSetup = seedTenant(zoneAhead, "领先时区租户");
        var behindSetup = seedTenant(zoneBehind, "滞后时区租户");

        // 1. 领先时区：已到期 EFFECTIVE 协议（expiryDate = aheadToday - 1）应自动到期，updated_by 为 NULL。
        UUID expiredAgreement = insertEffectiveAgreement(aheadSetup, "EXP-DUE", behindToday);
        // 2. 领先时区：已到期但正在 CHANGE 草稿中的协议应到期，并保留 pending_action = 'CHANGE' 与 working_revision_id。
        UUID expiredWithChange = insertEffectiveAgreement(aheadSetup, "EXP-CHG", behindToday);
        UUID changeWorkingRev = UUID.randomUUID();
        jdbc.update("INSERT INTO agr_agreement_revision(id, tenant_id, agreement_id, revision_kind, revision_status,"
                        + " base_revision_id, company_id, department_id, staff_id, counterparty_id, supplier_id,"
                        + " effective_date, expiry_date, currency, local_currency, local_rate, rate_source)"
                        + " VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), 'CHANGE', 'DRAFT',"
                        + " (SELECT current_revision_id FROM agr_agreement WHERE id=UUID_TO_BIN(?)),"
                        + " UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?),"
                        + " ?, ?, 'CNY', 'CNY', 1, 'MANUAL')",
                changeWorkingRev.toString(), aheadSetup.tenant().toString(), expiredWithChange.toString(),
                expiredWithChange.toString(), aheadSetup.company().toString(), aheadSetup.department().toString(),
                aheadSetup.staff().toString(), aheadSetup.partner().toString(), aheadSetup.partner().toString(),
                behindToday.minusDays(5), aheadToday.plusDays(30));
        jdbc.update("UPDATE agr_agreement SET working_revision_id=UUID_TO_BIN(?), pending_action='CHANGE' WHERE id=UUID_TO_BIN(?)",
                changeWorkingRev.toString(), expiredWithChange.toString());

        // 3. 领先时区：SUBMITTED 状态中的终止申请应跳过，不进入 EXPIRED。
        UUID submittedAgreement = insertEffectiveAgreement(aheadSetup, "EXP-SUB", behindToday);
        jdbc.update("UPDATE agr_agreement SET pending_action='TERMINATION', approval_state='SUBMITTED' WHERE id=UUID_TO_BIN(?)",
                submittedAgreement.toString());

        // 4. 滞后时区：expiryDate == behindToday（含当日有效），不应到期。
        UUID sameDayBehind = insertEffectiveAgreement(behindSetup, "EXP-SAFE", behindToday);

        int changedFirst = expireUseCase.expireDueAgreements();
        assertThat(changedFirst).isGreaterThanOrEqualTo(2);

        // 核对各记录状态与审计列。
        var rowDue = jdbc.queryForMap("SELECT status, BIN_TO_UUID(updated_by) updater, pending_action pending, BIN_TO_UUID(working_revision_id) working"
                + " FROM agr_agreement WHERE id=UUID_TO_BIN(?)", expiredAgreement.toString());
        assertThat(rowDue.get("status")).isEqualTo("EXPIRED");
        assertThat(rowDue.get("updater")).isNull();

        var rowChg = jdbc.queryForMap("SELECT status, BIN_TO_UUID(updated_by) updater, pending_action pending, BIN_TO_UUID(working_revision_id) working"
                + " FROM agr_agreement WHERE id=UUID_TO_BIN(?)", expiredWithChange.toString());
        assertThat(rowChg.get("status")).isEqualTo("EXPIRED");
        assertThat(rowChg.get("updater")).isNull();
        assertThat(rowChg.get("pending")).isEqualTo("CHANGE");
        assertThat(rowChg.get("working")).isEqualTo(changeWorkingRev.toString());

        assertThat(jdbc.queryForObject("SELECT status FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                String.class, submittedAgreement.toString())).isEqualTo("EFFECTIVE");
        assertThat(jdbc.queryForObject("SELECT status FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                String.class, sameDayBehind.toString())).isEqualTo("EFFECTIVE");

        // 第二次幂等扫描：目标条数应为 0（仅就以上四条测试协议计）。
        assertThat(expireUseCase.expireDueAgreements()).isZero();

        // 5. EXPIRED 协议提交变更审批并续期（expiryDate 设为未来日期）后应恢复 EFFECTIVE，版本号推进到 2。
        configureChangeWorkflow(aheadSetup);
        var line = Map.of(
                "productId", aheadSetup.product().toString(),
                "unitId", aheadSetup.unit().toString(),
                "quantity", 5,
                "purchaseUnitPrice", 100,
                "purchaseTaxRate", 0.13);
        var updateBody = new LinkedHashMap<String, Object>();
        updateBody.put("companyId", aheadSetup.company().toString());
        updateBody.put("departmentId", aheadSetup.department().toString());
        updateBody.put("staffId", aheadSetup.staff().toString());
        updateBody.put("counterpartyId", aheadSetup.partner().toString());
        updateBody.put("supplierId", aheadSetup.partner().toString());
        updateBody.put("effectiveDate", behindToday.minusDays(5).toString());
        updateBody.put("expiryDate", aheadToday.plusDays(60).toString());
        updateBody.put("currency", "CNY");
        updateBody.put("changeReason", "续期一年");
        updateBody.put("lines", List.of(line));
        updateBody.put("settlements", List.of(Map.of("side", "PURCHASE", "timing", "AFTER_DELIVERY",
                "paymentMethod", "WIRE_TRANSFER", "dueDateBasis", "DELIVERY_DATE", "ratio", 1)));
        updateBody.put("terms", List.of());

        long verBeforeUpdate = jdbc.queryForObject("SELECT version FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                Long.class, expiredWithChange.toString());
        mvc.perform(put(API + "/" + expiredWithChange).param("version", String.valueOf(verBeforeUpdate))
                        .cookie(aheadSetup.ownerSession()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(updateBody)))
                .andExpect(status().isNoContent());

        long verBeforeSubmit = jdbc.queryForObject("SELECT version FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                Long.class, expiredWithChange.toString());
        mvc.perform(post(API + "/" + expiredWithChange + ":submit-change")
                        .cookie(aheadSetup.ownerSession()).with(csrf())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + verBeforeSubmit + "}"))
                .andExpect(status().isNoContent());

        String taskId = awaitTask(aheadSetup.tenant().toString(), expiredWithChange.toString());
        mvc.perform(post("/api/workflow/tasks/{id}/actions", taskId).cookie(aheadSetup.ownerSession()).with(csrf())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"APPROVE\",\"values\":{}}"))
                .andExpect(status().isOk());

        for (int i = 0; i < 150; i++) {
            String currentStatus = jdbc.queryForObject("SELECT status FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                    String.class, expiredWithChange.toString());
            if ("EFFECTIVE".equals(currentStatus)) {
                break;
            }
            Thread.sleep(100);
        }
        var renewed = jdbc.queryForMap("SELECT status, revision_no revisionNo FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                expiredWithChange.toString());
        assertThat(renewed.get("status")).isEqualTo("EFFECTIVE");
        assertThat(((Number) renewed.get("revisionNo")).intValue()).isEqualTo(2);
    }

    private record TenantSetup(UUID tenant, UUID ownerAcc, UUID company, UUID department, UUID staff,
                               UUID partner, UUID product, UUID unit, Cookie ownerSession) {}

    private TenantSetup seedTenant(String timeZone, String name) throws Exception {
        UUID ownerAcc = UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(id, username, display_name, password_hash) VALUES(UUID_TO_BIN(?), ?, '到期测试员', 'unused')",
                ownerAcc.toString(), "exp-" + ownerAcc);
        administration.initializeAdministrator("admin-test");
        UUID admin = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class));
        UUID tenant = administration.createTenant(admin, UUID.randomUUID(), name, ownerAcc).id();

        jdbc.update("INSERT INTO tenant_parameter(tenant_id, parameter_key, parameter_value, updated_by)"
                        + " VALUES(UUID_TO_BIN(?), 'business.time-zone', ?, UUID_TO_BIN(?))"
                        + " ON DUPLICATE KEY UPDATE parameter_value=VALUES(parameter_value)",
                tenant.toString(), timeZone, ownerAcc.toString());

        UUID legalType = jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM tenant_organization_type WHERE tenant_id=UUID_TO_BIN(?) AND code='LEGAL_ENTITY'",
                UUID.class, tenant.toString());
        UUID deptType = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant_organization_type(id, tenant_id, code, name) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'DEPT', '部门')",
                deptType.toString(), tenant.toString());
        UUID company = UUID.randomUUID(), department = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant_organization_unit(id, tenant_id, code, type_id, name, enabled, local_currency) VALUES"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'CMP', UUID_TO_BIN(?), '测试公司', TRUE, 'CNY'),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'DEP', UUID_TO_BIN(?), '测试部门', TRUE, NULL)",
                company.toString(), tenant.toString(), legalType.toString(),
                department.toString(), tenant.toString(), deptType.toString());

        UUID staff = UUID.randomUUID();
        jdbc.update("INSERT INTO md_person(id, tenant_id, code, name) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'EMP-1', '测试员工')",
                staff.toString(), tenant.toString());
        jdbc.update("INSERT INTO tenant_person_organization(id, tenant_id, person_id, organization_id)"
                        + " VALUES(UUID_TO_BIN(UUID()), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?))",
                tenant.toString(), staff.toString(), department.toString());

        UUID partner = UUID.randomUUID();
        jdbc.update("INSERT INTO md_partner(id, tenant_id, code, name, enabled, partner_type) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'SUP', '供应商', TRUE, 'SUPPLIER')",
                partner.toString(), tenant.toString());
        UUID unit = UUID.randomUUID();
        jdbc.update("INSERT INTO md_product_unit_group(tenant_id, code, name) VALUES(UUID_TO_BIN(?), 'COUNT', '计数')",
                tenant.toString());
        jdbc.update("INSERT INTO md_product_unit(id, tenant_id, code, name, dimension_code, enabled) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'PCS', '个', 'COUNT', TRUE)",
                unit.toString(), tenant.toString());
        UUID product = UUID.randomUUID();
        jdbc.update("INSERT INTO md_product_v1(id, tenant_id, code, name, base_unit_id, status, structure_state)"
                        + " VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'P1', '测试商品', UUID_TO_BIN(?), 'ENABLED', 'COMPLETE')",
                product.toString(), tenant.toString(), unit.toString());

        var selected = mvc.perform(post("/bff/tenants/current").with(authenticated(ownerAcc.toString(), 0))
                        .with(csrf()).contentType("application/json").content("{\"tenantId\":\"" + tenant + "\"}"))
                .andExpect(status().isOk()).andReturn();
        Cookie cookie = selected.getResponse().getCookie("JSESSIONID");
        assertThat(cookie).isNotNull();
        return new TenantSetup(tenant, ownerAcc, company, department, staff, partner, product, unit, cookie);
    }

    private UUID insertEffectiveAgreement(TenantSetup s, String no, LocalDate expiryDate) {
        UUID agreementId = UUID.randomUUID(), revId = UUID.randomUUID();
        jdbc.update("INSERT INTO agr_agreement(id, tenant_id, agreement_no, agreement_type, status, pending_action,"
                        + " approval_round, revision_no, company_id, department_id, staff_id, version, created_by, updated_by)"
                        + " VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), ?, 'PURCHASE', 'EFFECTIVE', 'NONE', 1, 1,"
                        + " UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), 0, UUID_TO_BIN(?), UUID_TO_BIN(?))",
                agreementId.toString(), s.tenant().toString(), no, s.company().toString(), s.department().toString(),
                s.staff().toString(), s.ownerAcc().toString(), s.ownerAcc().toString());
        jdbc.update("INSERT INTO agr_agreement_revision(id, tenant_id, agreement_id, revision_kind, revision_status, revision_no,"
                        + " company_id, department_id, staff_id, counterparty_id, supplier_id, effective_date, expiry_date,"
                        + " currency, local_currency, local_rate, rate_source)"
                        + " VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), 'CREATE', 'EFFECTIVE', 1,"
                        + " UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?),"
                        + " ?, ?, 'CNY', 'CNY', 1, 'MANUAL')",
                revId.toString(), s.tenant().toString(), agreementId.toString(),
                s.company().toString(), s.department().toString(), s.staff().toString(),
                s.partner().toString(), s.partner().toString(), expiryDate.minusDays(10), expiryDate);
        jdbc.update("UPDATE agr_agreement SET current_revision_id=UUID_TO_BIN(?) WHERE id=UUID_TO_BIN(?)",
                revId.toString(), agreementId.toString());
        return agreementId;
    }

    private void configureChangeWorkflow(TenantSetup s) {
        String tenant = s.tenant().toString();
        String admin = jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class);
        var platform = new Context(tenant, admin, UUID.randomUUID().toString());
        var tenantAdmin = new Context(tenant, s.ownerAcc().toString(), UUID.randomUUID().toString());
        var revisions = jdbc.queryForList("SELECT revision FROM business_object_type WHERE object_type=?", Long.class, TYPE);
        bindings.activate(platform, TYPE, revisions.isEmpty() ? 0 : revisions.getFirst(), true);
        bindings.grant(platform, TYPE, tenant, true);
        String capability = "supplyAgreementChangeApproval";
        String defId = UUID.randomUUID().toString();
        var model = new WorkflowModel("协议变更审批", TYPE, "change", Mode.APPROVAL, capability, List.of(),
                List.of(new Node("start", "start", Kind.START, List.of(), Completion.ALL, false, null, Set.of(), Map.of(), 2, 3600, null, true),
                        new Node("review", "review", Kind.REVIEW, List.of(new Person("MEMBER", s.ownerAcc().toString())),
                                Completion.ALL, true, null, Set.of(), Map.of(), 2, 3600, null, true),
                        new Node("end", "end", Kind.END, List.of(), Completion.ALL, false, null, Set.of(), Map.of(), 2, 3600, null, true)),
                List.of(new Edge("start", "review", null, null, false), new Edge("review", "end", null, null, false)),
                Map.of("APPROVED", capability, "REJECTED", capability, "WITHDRAWN", capability),
                List.of(), capability);
        workflow.save(new WorkflowContext(tenant, s.ownerAcc().toString(), UUID.randomUUID().toString()), defId, -1, model);
        workflow.publish(new WorkflowContext(tenant, s.ownerAcc().toString(), UUID.randomUUID().toString()), defId, 0);
        bindings.save(tenantAdmin, TYPE, -1, List.of(new Binding(UUID.randomUUID().toString(), "变更审批", defId, 1,
                List.of(new Condition("agreementType", "EQ", "PURCHASE")), "submitChange", "WORKFLOW",
                TYPE + ".submitChange", null)));
        bindings.publish(tenantAdmin, TYPE, 0);
    }

    private String awaitTask(String tenant, String agreementId) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            var rows = jdbc.queryForList("""
                    SELECT t.id FROM wf_task t JOIN wf_instance i ON i.tenant_id=t.tenant_id AND i.id=t.instance_id
                    WHERE t.tenant_id=? AND i.object_id=? AND t.state='OPEN'
                    """, String.class, tenant, agreementId);
            if (!rows.isEmpty()) {
                return rows.getFirst();
            }
            Thread.sleep(100);
        }
        throw new AssertionError("审批任务未生成");
    }
}
