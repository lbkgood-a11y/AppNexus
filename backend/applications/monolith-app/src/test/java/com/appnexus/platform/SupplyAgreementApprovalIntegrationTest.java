package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.appnexus.contracts.businessobject.BusinessObjects.Binding;
import com.appnexus.contracts.businessobject.BusinessObjects.Condition;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.workflow.WorkflowContext;
import com.appnexus.platform.businessobject.BusinessObjectManagement;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import com.appnexus.supplychain.agreement.application.agreement.AgreementApprovalRuntime;
import com.appnexus.workflow.application.WorkflowRuntime;
import com.appnexus.workflow.core.WorkflowModel;
import com.appnexus.workflow.core.WorkflowModel.*;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** 使用真实会话、统一授权、Flowable 和仓储事务验证协议的提交、审批回写、变更与终止。 */
@SpringBootTest(properties = {"app.workflow.engine.enabled=true", "app.workflow.worker.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("local")
class SupplyAgreementApprovalIntegrationTest extends WorkflowDatabaseTestSupport {
    private static final String TYPE = "SupplyAgreement";
    private static final String API = "/api/supply-agreements";
    private static final Map<String, String> CAPABILITIES = Map.of(
            "create", "supplyAgreementApproval", "change", "supplyAgreementChangeApproval",
            "termination", "supplyAgreementTerminationApproval");
    private static final Map<String, String> OPERATIONS = Map.of(
            "create", "submit", "change", "submitChange", "termination", "terminate");
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MyBatisPlatformAdministration administration;
    @Autowired BusinessObjectManagement bindings;
    @Autowired WorkflowRuntime workflow;
    @Autowired AgreementApprovalRuntime runtime;
    @Autowired PlatformTransactionManager transactions;

    /** 提交、通过、重放、驳回重提和撤回都只推进一次；审批中不得修改、删除或再次提交。 */
    @Test
    void submitApproveRejectResubmitAndWithdrawKeepOneRoundPerDelivery() throws Exception {
        var party = party();
        var fixture = new Fixture(party.tenant());
        String id = create(party.owner(), fixture.purchase("APPROVAL-1"));

        submit(party.owner(), id, 0, 409, "AGREEMENT_APPROVAL_REQUIRED");
        assertThat(approvals(party.tenant().toString(), id)).isZero();
        assertThat(state(party.tenant().toString(), id)).isEqualTo("DRAFT:null");

        configure(party);
        submit(party.outsider(), id, 0, 403, "AGREEMENT_ACCESS_DENIED");
        // 未授予提交权限的本租户普通成员在统一操作拦截器即被阻断。
        submit(party.ordinary(), id, 0, 403, "OPERATION_NOT_AUTHORIZED");
        submit(party.owner(), id, 9, 409, "AGREEMENT_VERSION_CONFLICT");
        submit(party.owner(), id, 0, 204, null);
        assertThat(state(party.tenant().toString(), id)).isEqualTo("DRAFT:SUBMITTED");
        assertThat(approvals(party.tenant().toString(), id)).isEqualTo(1);
        assertThat(instances(party.tenant().toString(), id)).isEqualTo(1);
        assertThat(pendingAction(party.tenant().toString(), id)).isEqualTo("CREATE");

        mvc.perform(put(API + "/" + id).cookie(party.owner()).with(csrf()).param("version", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(fixture.purchase("APPROVAL-1"))))
                .andExpect(status().isConflict());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete(API + "/" + id).cookie(party.owner()).with(csrf()).param("version", "1"))
                .andExpect(status().isConflict());
        submit(party.owner(), id, 1, 409, "AGREEMENT_STATE_CONFLICT");
        assertThat(instances(party.tenant().toString(), id)).isEqualTo(1);

        String firstInstance = instance(party.tenant().toString(), id);
        deniedAction(party.owner(), task(party.tenant().toString(), id));
        action(party.reviewer(), task(party.tenant().toString(), id), "APPROVE", 200);
        awaitDelivered(party.tenant().toString(), id, "EFFECTIVE:APPROVED");
        long version = version(party.tenant().toString(), id);
        assertThat(revisionNo(party.tenant().toString(), id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agr_agreement_revision WHERE agreement_id=UUID_TO_BIN(?)"
                + " AND revision_status='EFFECTIVE'", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT current_revision_id IS NOT NULL AND working_revision_id IS NULL"
                + " AND first_effective_at IS NOT NULL AND current_effective_at IS NOT NULL FROM agr_agreement"
                + " WHERE id=UUID_TO_BIN(?)", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT result FROM agr_agreement_approval WHERE agreement_id=UUID_TO_BIN(?)"
                + " AND round_no=1", String.class, id)).isEqualTo("APPROVED");

        // 同一终态重复投递只应用一次。
        replayTerminal(party.tenant().toString(), id);
        awaitDelivered(party.tenant().toString(), id, "EFFECTIVE:APPROVED");
        assertThat(version(party.tenant().toString(), id)).isEqualTo(version);

        // 发起变更后提交变更审批；驳回后变更草稿回到可编辑状态，生效修订不受影响。
        String change = change(party.owner(), id, version);
        assertThat(pendingAction(party.tenant().toString(), id)).isEqualTo("CHANGE");
        assertThat(jdbc.queryForObject("SELECT revision_kind FROM agr_agreement_revision WHERE id=UUID_TO_BIN(?)",
                String.class, change)).isEqualTo("CHANGE");
        assertThat(lineKeys(party.tenant().toString(), id)).hasSize(1);
        var changed = fixture.purchase("APPROVAL-1");
        changed.put("changeReason", "调整交付数量");
        changed.put("lines", List.of(Map.of("productId", fixture.product.toString(), "unitId", fixture.unit.toString(),
                "quantity", 3, "purchaseUnitPrice", 56.50, "purchaseTaxRate", 0.13)));
        mvc.perform(put(API + "/" + id).cookie(party.owner()).with(csrf())
                        .param("version", String.valueOf(version(party.tenant().toString(), id)))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(changed)))
                .andExpect(status().isNoContent());
        command(party.owner(), API + "/" + id + ":submit-change", Map.of("version", version(party.tenant().toString(), id)), 204);
        action(party.reviewer(), task(party.tenant().toString(), id), "REJECT", 200);
        awaitDelivered(party.tenant().toString(), id, "EFFECTIVE:REJECTED");
        assertThat(pendingAction(party.tenant().toString(), id)).isEqualTo("CHANGE");
        assertThat(revisionNo(party.tenant().toString(), id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT revision_status FROM agr_agreement_revision WHERE id=UUID_TO_BIN(?)",
                String.class, change)).isEqualTo("DRAFT");

        // 重新提交生成新轮次（第 3 轮）和新实例；旧轮次的终态重放不得改动当前轮次。
        command(party.owner(), API + "/" + id + ":submit-change", Map.of("version", version(party.tenant().toString(), id)), 204);
        assertThat(approvals(party.tenant().toString(), id)).isEqualTo(3);
        assertThat(instances(party.tenant().toString(), id)).isEqualTo(3);
        replayTerminalOf(party.tenant().toString(), firstInstance);
        awaitAttempted(party.tenant().toString(), firstInstance);
        assertThat(state(party.tenant().toString(), id)).isEqualTo("EFFECTIVE:SUBMITTED");
        assertThat(jdbc.queryForObject("SELECT result FROM agr_agreement_approval WHERE agreement_id=UUID_TO_BIN(?)"
                + " AND round_no=1", String.class, id)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT result FROM agr_agreement_approval WHERE agreement_id=UUID_TO_BIN(?)"
                + " AND round_no=2", String.class, id)).isEqualTo("REJECTED");

        // 发起人撤回当前轮次（第 3 轮）后回到可编辑的变更草稿。
        mvc.perform(post("/api/workflow/instances/{id}/withdraw", instance(party.tenant().toString(), id)).cookie(party.owner())
                        .with(csrf()).header("Idempotency-Key", id()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"补充资料后重提\"}"))
                .andExpect(status().isOk());
        awaitDelivered(party.tenant().toString(), id, "EFFECTIVE:WITHDRAWN");
        assertThat(pendingAction(party.tenant().toString(), id)).isEqualTo("CHANGE");
        assertThat(jdbc.queryForObject("SELECT revision_status FROM agr_agreement_revision WHERE id=UUID_TO_BIN(?)",
                String.class, change)).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT result FROM agr_agreement_approval WHERE agreement_id=UUID_TO_BIN(?)"
                + " AND round_no=3", String.class, id)).isEqualTo("WITHDRAWN");
    }

    /** 变更通过后封存旧版本并切换生效版本；放弃变更保留历史；终止通过后不可再变更。 */
    @Test
    void changeApprovalSupersedesOldRevisionAndTerminationEndsTheAgreement() throws Exception {
        var party = party();
        var fixture = new Fixture(party.tenant());
        configure(party);
        String id = create(party.owner(), fixture.purchase("APPROVAL-2"));
        submit(party.owner(), id, 0, 204, null);
        action(party.reviewer(), task(party.tenant().toString(), id), "APPROVE", 200);
        awaitDelivered(party.tenant().toString(), id, "EFFECTIVE:APPROVED");
        String effective = jdbc.queryForObject("SELECT BIN_TO_UUID(current_revision_id) FROM agr_agreement"
                + " WHERE id=UUID_TO_BIN(?)", String.class, id);

        String abandoned = change(party.owner(), id, version(party.tenant().toString(), id));
        command(party.owner(), API + "/" + id + ":discard-change", Map.of("version", version(party.tenant().toString(), id)), 204);
        assertThat(pendingAction(party.tenant().toString(), id)).isEqualTo("NONE");
        assertThat(jdbc.queryForObject("SELECT CONCAT(revision_status,':',discard_reason) FROM agr_agreement_revision"
                + " WHERE id=UUID_TO_BIN(?)", String.class, abandoned)).isEqualTo("DISCARDED:USER");
        assertThat(jdbc.queryForObject("SELECT BIN_TO_UUID(current_revision_id) FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                String.class, id)).isEqualTo(effective);

        String change = change(party.owner(), id, version(party.tenant().toString(), id));
        String existingLineKey = lineKeys(party.tenant().toString(), id).getFirst();
        var changed = fixture.purchase("APPROVAL-2");
        changed.put("changeReason", "延长有效期");
        changed.put("expiryDate", LocalDate.of(2028, 11, 30).toString());
        changed.put("lines", List.of(Map.of("lineKey", existingLineKey, "productId", fixture.product.toString(),
                "unitId", fixture.unit.toString(), "quantity", 2,
                "purchaseUnitPrice", new BigDecimal("56.50"), "purchaseTaxRate", new BigDecimal("0.13"))));
        mvc.perform(put(API + "/" + id).cookie(party.owner()).with(csrf())
                        .param("version", String.valueOf(version(party.tenant().toString(), id)))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(changed)))
                .andExpect(status().isNoContent());
        command(party.owner(), API + "/" + id + ":submit-change", Map.of("version", version(party.tenant().toString(), id)), 204);
        action(party.reviewer(), task(party.tenant().toString(), id), "APPROVE", 200);
        awaitDelivered(party.tenant().toString(), id, "EFFECTIVE:APPROVED");
        assertThat(revisionNo(party.tenant().toString(), id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT revision_status FROM agr_agreement_revision WHERE id=UUID_TO_BIN(?)",
                String.class, effective)).isEqualTo("SUPERSEDED");
        assertThat(jdbc.queryForObject("SELECT CONCAT(revision_status,':',revision_no) FROM agr_agreement_revision"
                + " WHERE id=UUID_TO_BIN(?)", String.class, change)).isEqualTo("EFFECTIVE:2");
        assertThat(jdbc.queryForObject("SELECT BIN_TO_UUID(current_revision_id) FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                String.class, id)).isEqualTo(change);
        assertThat(lineKeys(party.tenant().toString(), id)).hasSize(1);

        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        command(party.owner(), API + "/" + id + ":terminate", Map.of("version", version(party.tenant().toString(), id),
                "terminationDate", today.toString(), "reason", "业务调整"), 204);
        assertThat(state(party.tenant().toString(), id)).isEqualTo("EFFECTIVE:SUBMITTED");
        assertThat(pendingAction(party.tenant().toString(), id)).isEqualTo("TERMINATION");
        command(party.owner(), API + "/" + id + ":change", Map.of("version", version(party.tenant().toString(), id)), 409);
        action(party.reviewer(), task(party.tenant().toString(), id), "APPROVE", 200);
        awaitDelivered(party.tenant().toString(), id, "TERMINATED:APPROVED");
        assertThat(jdbc.queryForObject("SELECT termination_date FROM agr_agreement WHERE id=UUID_TO_BIN(?)",
                LocalDate.class, id)).isEqualTo(today);
        command(party.owner(), API + "/" + id + ":change", Map.of("version", version(party.tenant().toString(), id)), 409)
                .andExpect(jsonPath("$.code").value("AGREEMENT_RENEWAL_NOT_ALLOWED"));
    }

    /** 提交校验不通过时不产生审批轮次或实例；伪造实例的终态不得写入。 */
    @Test
    void invalidSubmissionsAndForgedDeliveriesLeaveNoRoundBehind() throws Exception {
        var party = party();
        var fixture = new Fixture(party.tenant());
        configure(party);

        String noLines = create(party.owner(), fixture.purchase("APPROVAL-3"));
        var empty = fixture.purchase("APPROVAL-3");
        empty.put("lines", List.of());
        mvc.perform(put(API + "/" + noLines).cookie(party.owner()).with(csrf()).param("version", "0")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(empty)))
                .andExpect(status().isNoContent());
        submit(party.owner(), noLines, 1, 400, "AGREEMENT_LINES_REQUIRED");
        assertThat(approvals(party.tenant().toString(), noLines)).isZero();
        assertThat(instances(party.tenant().toString(), noLines)).isZero();
        assertThat(state(party.tenant().toString(), noLines)).isEqualTo("DRAFT:null");

        String unbalanced = create(party.owner(), fixture.purchase("APPROVAL-4"));
        var half = fixture.purchase("APPROVAL-4");
        half.put("settlements", List.of(Map.of("side", "PURCHASE", "timing", "AFTER_DELIVERY",
                "paymentMethod", "WIRE_TRANSFER", "dueDateBasis", "DELIVERY_DATE", "ratio", 0.5)));
        mvc.perform(put(API + "/" + unbalanced).cookie(party.owner()).with(csrf()).param("version", "0")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(half)))
                .andExpect(status().isNoContent());
        submit(party.owner(), unbalanced, 1, 400, "AGREEMENT_SETTLEMENT_MISMATCH");
        assertThat(approvals(party.tenant().toString(), unbalanced)).isZero();

        String disabled = create(party.owner(), fixture.purchase("APPROVAL-5"));
        jdbc.update("UPDATE tenant_dictionary_item i JOIN tenant_dictionary d ON d.id=i.dictionary_id"
                + " SET i.status='DISABLED' WHERE d.tenant_id=UUID_TO_BIN(?) AND d.code='supply_payment_method'"
                + " AND i.item_value='WIRE_TRANSFER'", party.tenant().toString());
        submit(party.owner(), disabled, 0, 400, "AGREEMENT_REFERENCE_UNAVAILABLE");
        assertThat(approvals(party.tenant().toString(), disabled)).isZero();
        // 恢复字典项，避免后续用例因同一租户的支付方式不可用而失败。
        jdbc.update("UPDATE tenant_dictionary_item i JOIN tenant_dictionary d ON d.id=i.dictionary_id"
                + " SET i.status='ENABLED' WHERE d.tenant_id=UUID_TO_BIN(?) AND d.code='supply_payment_method'"
                + " AND i.item_value='WIRE_TRANSFER'", party.tenant().toString());

        String id = create(party.owner(), fixture.purchase("APPROVAL-6"));
        submit(party.owner(), id, 0, 204, null);
        long frozen = version(party.tenant().toString(), id);
        var template = new TransactionTemplate(transactions);
        assertThatThrownBy(() -> template.executeWithoutResult(status -> runtime.completeApproval(
                new Context(party.tenant().toString(), party.ownerAccount().toString(), id()), id, frozen,
                "forged-delivery", "forged-instance", "APPROVED")))
                .isInstanceOf(Rejection.class);
        assertThat(state(party.tenant().toString(), id)).isEqualTo("DRAFT:SUBMITTED");
        assertThat(version(party.tenant().toString(), id)).isEqualTo(frozen);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agr_agreement_approval WHERE agreement_id=UUID_TO_BIN(?)"
                + " AND result IS NOT NULL", Integer.class, id)).isZero();
    }

    private record Party(UUID tenant, UUID ownerAccount, UUID reviewerAccount, UUID ordinaryAccount,
                         Cookie owner, Cookie reviewer, Cookie ordinary, Cookie outsider) {
    }

    private Party party() throws Exception {
        administration.initializeAdministrator("admin-test");
        UUID admin = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class));
        UUID owner = account(), reviewer = account(), ordinary = account(), outsider = account();
        UUID tenant = administration.createTenant(admin, UUID.randomUUID(), "协议审批测试租户", owner).id();
        UUID foreign = administration.createTenant(admin, UUID.randomUUID(), "协议审批外租户", outsider).id();
        administration.addMember(admin, tenant, reviewer);
        administration.addMember(admin, tenant, ordinary);
        return new Party(tenant, owner, reviewer, ordinary, session(owner, tenant), session(reviewer, tenant),
                session(ordinary, tenant), session(outsider, foreign));
    }

    /** 平台启用对象并授权租户；租户为三种用途各发布一个流程并按协议类型条件绑定。 */
    private void configure(Party party) {
        String tenant = party.tenant().toString();
        String admin = jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",
                String.class);
        var platform = new Context(tenant, admin, id());
        var tenantAdmin = new Context(tenant, party.ownerAccount().toString(), id());
        // 平台对象启停是全局状态且带乐观版本；同一测试类多个方法共用数据库，按当前修订号幂等启用。
        var revisions = jdbc.queryForList("SELECT revision FROM business_object_type WHERE object_type=?",
                Long.class, TYPE);
        bindings.activate(platform, TYPE, revisions.isEmpty() ? 0 : revisions.getFirst(), true);
        bindings.grant(platform, TYPE, tenant, true);
        List<Binding> configured = new ArrayList<>();
        for (var purpose : List.of("create", "change", "termination")) {
            String capability = CAPABILITIES.get(purpose);
            String operation = OPERATIONS.get(purpose);
            String definition = id();
            var model = new WorkflowModel("协议" + purpose, TYPE, purpose, Mode.APPROVAL, capability, List.of(),
                    List.of(node("start", Kind.START, List.of()),
                            node("review", Kind.REVIEW, List.of(new Person("MEMBER", party.reviewerAccount().toString()))),
                            node("end", Kind.END, List.of())),
                    List.of(new Edge("start", "review", null, null, false),
                            new Edge("review", "end", null, null, false)),
                    Map.of("APPROVED", capability, "REJECTED", capability, "WITHDRAWN", capability),
                    List.of(), capability);
            workflow.save(new WorkflowContext(tenant, party.ownerAccount().toString(), id()), definition, -1, model);
            workflow.publish(new WorkflowContext(tenant, party.ownerAccount().toString(), id()), definition, 0);
            configured.add(new Binding(id(), "协议" + purpose, definition, 1,
                    List.of(new Condition("agreementType", "EQ", "PURCHASE")), operation, "WORKFLOW",
                    TYPE + "." + operation, null));
        }
        bindings.save(tenantAdmin, TYPE, -1, configured);
        bindings.publish(tenantAdmin, TYPE, 0);
    }

    private static Node node(String id, Kind kind, List<Person> people) {
        return new Node(id, id, kind, people, Completion.ALL, false, null, Set.of(), Map.of(), 2, 3600, null, true);
    }

    /** 构造一份可通过引用、组织和字典校验的采购协议草稿输入。 */
    private final class Fixture {
        private final UUID tenant;
        private final UUID company;
        private final UUID department;
        private final UUID staff;
        private final UUID counterparty;
        private final UUID supplier;
        private final UUID product;
        private final UUID unit;

        Fixture(UUID tenant) {
            this.tenant = tenant;
            String t = tenant.toString();
            String business = type(t, "BUSINESS", "业务组织");
            String legal = type(t, "LEGAL_ENTITY", "法人组织");
            this.company = unit(t, legal, "CNY");
            this.department = unit(t, business, null);
            this.staff = person(t);
            jdbc.update("INSERT INTO tenant_person_organization(id,tenant_id,person_id,organization_id)"
                    + " VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",
                    t, staff.toString(), department.toString());
            this.counterparty = partner(t, "APPROVAL-PARTY", "PARTNER");
            this.supplier = partner(t, "APPROVAL-SUPPLIER", "SUPPLIER");
            this.product = product(t);
            this.unit = productUnit(t);
        }

        Map<String, Object> purchase(String number) {
            var draft = new LinkedHashMap<String, Object>();
            draft.put("agreementNo", number);
            draft.put("agreementType", "PURCHASE");
            draft.put("companyId", company.toString());
            draft.put("departmentId", department.toString());
            draft.put("staffId", staff.toString());
            draft.put("counterpartyId", counterparty.toString());
            draft.put("supplierId", supplier.toString());
            draft.put("effectiveDate", LocalDate.of(2026, 12, 1).toString());
            draft.put("expiryDate", LocalDate.of(2027, 11, 30).toString());
            draft.put("currency", "CNY");
            draft.put("lines", List.of(Map.of("productId", product.toString(), "unitId", unit.toString(),
                    "quantity", 2, "purchaseUnitPrice", new BigDecimal("56.50"), "purchaseTaxRate", new BigDecimal("0.13"))));
            draft.put("settlements", List.of(Map.of("side", "PURCHASE", "timing", "AFTER_DELIVERY",
                    "paymentMethod", "WIRE_TRANSFER", "dueDateBasis", "DELIVERY_DATE", "ratio", 1)));
            draft.put("terms", List.of(Map.of("termLevel", 1, "title", "交付条款", "content", "按合同约定交付")));
            return draft;
        }

        /** 租户开通已预置 BUSINESS、LEGAL_ENTITY 等类型时复用，按编码判重，避免唯一键冲突。 */
        private String type(String tenant, String code, String name) {
            var existing = jdbc.queryForList("SELECT BIN_TO_UUID(id) FROM tenant_organization_type"
                    + " WHERE tenant_id=UUID_TO_BIN(?) AND code=?", String.class, tenant, code);
            if (!existing.isEmpty()) {
                return existing.getFirst();
            }
            String id = UUID.randomUUID().toString();
            jdbc.update("INSERT INTO tenant_organization_type(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?)",
                    tenant, id, code, name);
            return id;
        }

        private UUID unit(String tenant, String typeId, String localCurrency) {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO tenant_organization_unit(tenant_id,id,code,type_id,name,local_currency)"
                            + " VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,UUID_TO_BIN(?),?,?)",
                    tenant, id.toString(), "U-" + id.toString().substring(0, 8), typeId,
                    "组织-" + id.toString().substring(0, 4), localCurrency);
            return id;
        }

        private UUID person(String tenant) {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO md_person(id,tenant_id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?)",
                    id.toString(), tenant, "P-" + id.toString().substring(0, 8), "协议业务员");
            return id;
        }

        private UUID partner(String tenant, String code, String role) {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO md_partner(id,tenant_id,code,name,partner_type,enabled)"
                            + " VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,?,TRUE)",
                    id.toString(), tenant, code + "-" + id.toString().substring(0, 6), code, role);
            return id;
        }

        private UUID product(String tenant) {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO md_product_v1(id,tenant_id,code,name,status,structure_state)"
                            + " VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,'ENABLED','COMPLETE')",
                    id.toString(), tenant, "PRD-" + id.toString().substring(0, 6), "协议商品");
            return id;
        }

        private UUID productUnit(String tenant) {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO md_product_unit_group(tenant_id,code,name) VALUES(UUID_TO_BIN(?),'COUNT','计数')"
                    + " ON DUPLICATE KEY UPDATE name=name", tenant);
            jdbc.update("INSERT INTO md_product_unit(id,tenant_id,code,name,dimension_code)"
                            + " VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,'COUNT')",
                    id.toString(), tenant, "UNIT-" + id.toString().substring(0, 6), "件");
            return id;
        }
    }

    private UUID account() {
        UUID account = UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash)"
                + " VALUES(UUID_TO_BIN(?),?,'协议审批测试账号','unused')", account.toString(), "agreement-approval-" + account);
        return account;
    }

    private Cookie session(UUID account, UUID tenant) throws Exception {
        return mvc.perform(post("/bff/tenants/current").with(authenticated(account.toString(), 0)).with(csrf())
                        .contentType("application/json").content("{\"tenantId\":\"" + tenant + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("JSESSIONID");
    }

    private String create(Cookie session, Map<String, Object> draft) throws Exception {
        var created = mvc.perform(post(API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(draft)))
                .andExpect(status().isCreated()).andReturn();
        return json.readTree(created.getResponse().getContentAsString()).get("id").asString();
    }

    private String change(Cookie session, String id, long version) throws Exception {
        var result = command(session, API + "/" + id + ":change", Map.of("version", version), 200).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("workingRevisionId").asString();
    }

    private org.springframework.test.web.servlet.ResultActions command(Cookie session, String path,
                                                                        Map<String, Object> body, int expected)
            throws Exception {
        return mvc.perform(post(path).cookie(session).with(csrf()).header("Idempotency-Key", id())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().is(expected));
    }

    private void submit(Cookie session, String id, long version, int expected, String code) throws Exception {
        var result = command(session, API + "/" + id + ":submit", Map.of("version", version), expected);
        if (code != null) {
            result.andExpect(jsonPath("$.code").value(code));
        }
    }

    private void action(Cookie session, String task, String action, int expected) throws Exception {
        mvc.perform(post("/api/workflow/tasks/{id}/actions", task).cookie(session).with(csrf())
                        .header("Idempotency-Key", id()).contentType("application/json")
                        .content("{\"action\":\"" + action + "\",\"values\":{}}"))
                .andExpect(status().is(expected));
    }

    /** 非本节点审核人不能办理任务。 */
    private void deniedAction(Cookie session, String task) throws Exception {
        mvc.perform(post("/api/workflow/tasks/{id}/actions", task).cookie(session).with(csrf())
                        .header("Idempotency-Key", id()).contentType("application/json")
                        .content("{\"action\":\"APPROVE\",\"values\":{}}"))
                .andExpect(status().is4xxClientError());
    }

    /** 定时扫描器需独立消费队列；测试不能调用手动 dispatch 代替自动签发。 */
    private void awaitDelivered(String tenant, String id, String expected) throws InterruptedException {
        for (int attempts = 0; attempts < 150; attempts++) {
            if (expected.equals(state(tenant, id)) && Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM wf_job j JOIN wf_instance w ON w.tenant_id=j.tenant_id AND w.id=j.instance_id
                    WHERE w.tenant_id=? AND w.object_id=? AND j.kind='TERMINAL' AND j.state='DONE')
                    """, Boolean.class, tenant, id))) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(state(tenant, id)).as("终态交付状态").isEqualTo(expected);
        throw new AssertionError("终态作业未完成");
    }

    private void replayTerminal(String tenant, String id) {
        jdbc.update("""
                UPDATE wf_job j JOIN wf_instance w ON w.tenant_id=j.tenant_id AND w.id=j.instance_id
                SET j.state='READY', j.due_at=CURRENT_TIMESTAMP(6)
                WHERE w.tenant_id=? AND w.object_id=? AND j.kind='TERMINAL' AND j.state='DONE'
                """, tenant, id);
    }

    private void replayTerminalOf(String tenant, String instance) {
        jdbc.update("UPDATE wf_job SET state='READY', due_at=CURRENT_TIMESTAMP(6)"
                + " WHERE tenant_id=? AND instance_id=? AND kind='TERMINAL' AND state='DONE'", tenant, instance);
    }

    private void awaitAttempted(String tenant, String instance) throws InterruptedException {
        for (int attempts = 0; attempts < 150; attempts++) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM wf_job WHERE tenant_id=? AND instance_id=?"
                    + " AND kind='TERMINAL' AND (state<>'READY' OR attempts>0)", Integer.class, tenant, instance) > 0) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("旧轮次终态作业未被扫描");
    }

    private String task(String tenant, String id) {
        return jdbc.queryForObject("""
                SELECT t.id FROM wf_task t JOIN wf_instance i ON i.tenant_id=t.tenant_id AND i.id=t.instance_id
                WHERE i.tenant_id=? AND i.object_id=? AND t.state='OPEN' ORDER BY t.created_at DESC LIMIT 1
                """, String.class, tenant, id);
    }

    private String instance(String tenant, String id) {
        return jdbc.queryForObject("SELECT id FROM wf_instance WHERE tenant_id=? AND object_id=?"
                + " ORDER BY created_at DESC LIMIT 1", String.class, tenant, id);
    }

    private String state(String tenant, String id) {
        return jdbc.queryForObject("SELECT CONCAT(status,':',IFNULL(approval_state,'null')) FROM agr_agreement"
                + " WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)", String.class, tenant, id);
    }

    private String pendingAction(String tenant, String id) {
        return jdbc.queryForObject("SELECT pending_action FROM agr_agreement WHERE id=UUID_TO_BIN(?)", String.class, id);
    }

    private long version(String tenant, String id) {
        return jdbc.queryForObject("SELECT version FROM agr_agreement WHERE id=UUID_TO_BIN(?)", Long.class, id);
    }

    private int revisionNo(String tenant, String id) {
        return jdbc.queryForObject("SELECT revision_no FROM agr_agreement WHERE id=UUID_TO_BIN(?)", Integer.class, id);
    }

    private int approvals(String tenant, String id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM agr_agreement_approval WHERE tenant_id=UUID_TO_BIN(?)"
                + " AND agreement_id=UUID_TO_BIN(?)", Integer.class, tenant, id);
    }

    private int instances(String tenant, String id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM wf_instance WHERE tenant_id=? AND object_id=?",
                Integer.class, tenant, id);
    }

    private List<String> lineKeys(String tenant, String id) {
        return jdbc.queryForList("SELECT DISTINCT BIN_TO_UUID(line_key) FROM agr_agreement_line l"
                + " JOIN agr_agreement_revision r ON r.tenant_id=l.tenant_id AND r.id=l.revision_id"
                + " WHERE r.agreement_id=UUID_TO_BIN(?)", String.class, id);
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
