package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.DataGrantRules;
import com.appnexus.platform.authorization.DataScopeAuthorization.ScopeType;
import com.appnexus.platform.authorization.RoleManagement;
import com.appnexus.platform.authorization.RolePermissionManagement;
import com.appnexus.platform.authorization.SubjectRoleManagement;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences.ReferenceQuery;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** 在隔离 MySQL 和会话容器中验证三类菜单共用接口的真实隔离与历史查询。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class SupplyAgreementReadIntegrationTest extends DatabaseTestSupport {
    private static final String API = "/api/supply-agreements";
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired AgreementReferences references;
    @Autowired RoleManagement roles;
    @Autowired RolePermissionManagement rolePermissions;
    @Autowired SubjectRoleManagement subjectRoles;
    @Autowired com.appnexus.platform.persistence.organization.OrganizationAdministratorBootstrap bootstrap;

    @Test
    void allThreeTypesUseAuthorizedPaginationAndRejectOtherTenantAndUnprivilegedMembers() throws Exception {
        UUID tenant = tenant();
        UUID foreignTenant = tenant();
        var admin = member(tenant);
        var ordinary = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        Cookie adminCookie = session(tenant, admin);
        Cookie ordinaryCookie = session(tenant, ordinary);
        UUID foreign = agreement(foreignTenant, "PURCHASE", "FOREIGN", admin.account());

        for (String type : List.of("PURCHASE", "SALES", "TRIPARTITE")) {
            UUID id = agreement(tenant, type, "IT-" + type, admin.account());
            mvc.perform(get(API).cookie(adminCookie).param("agreementType", type)
                    .param("pageSize", "1").param("keyword", "IT-"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.rows[0].id").value(id.toString()))
                    .andExpect(jsonPath("$.rows[0].agreementType").value(type));
            mvc.perform(get(API).cookie(adminCookie).param("agreementType", type)
                    .param("pageSize", "1").param("page", "2"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.rows").isEmpty());
            mvc.perform(get(API + "/" + id).cookie(adminCookie)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.current.header.currency").value("CNY"));
            mvc.perform(get(API + "/" + id + "/revisions").cookie(adminCookie)).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].revisionNo").value(1));
            mvc.perform(get(API + "/" + id + "/revisions/1").cookie(adminCookie)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.header.revisionNo").value(1));
            mvc.perform(get(API + "/" + id + "/approvals").cookie(adminCookie)).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].purpose").value("CREATE"));
            mvc.perform(get(API + "/" + id).cookie(ordinaryCookie)).andExpect(status().isForbidden());
        }

        mvc.perform(get(API + "/" + foreign).cookie(adminCookie)).andExpect(status().isForbidden());
        mvc.perform(get(API + "/" + foreign + "/revisions/1").cookie(adminCookie)).andExpect(status().isForbidden());
        mvc.perform(get(API).cookie(ordinaryCookie).param("agreementType", "PURCHASE"))
                .andExpect(status().isForbidden());
    }

    @Test
    void draftDeletionRejectsRevokedStateAndVersionAndRemovesOwnedRows() throws Exception {
        UUID tenant = tenant();
        var admin = member(tenant);
        var ordinary = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        Cookie authorized = session(tenant, admin), denied = session(tenant, ordinary);
        UUID effective = agreement(tenant, "SALES", "IT-EFFECTIVE", admin.account());
        UUID draft = agreement(tenant, "SALES", "IT-DRAFT", admin.account());
        String revision = jdbc.queryForObject(
                "SELECT BIN_TO_UUID(current_revision_id) FROM agr_agreement WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",
                String.class, tenant.toString(), draft.toString());
        jdbc.update("""
                UPDATE agr_agreement SET status='DRAFT', revision_no=0, working_revision_id=current_revision_id,
                    current_revision_id=NULL, approval_state='REJECTED'
                WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)
                """, tenant.toString(), draft.toString());
        jdbc.update("UPDATE agr_agreement_revision SET revision_status='DRAFT', revision_no=NULL WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",
                tenant.toString(), revision);
        jdbc.update("UPDATE agr_agreement_approval SET result='REJECTED' WHERE tenant_id=UUID_TO_BIN(?) AND agreement_id=UUID_TO_BIN(?)",
                tenant.toString(), draft.toString());
        jdbc.update("""
                INSERT INTO agr_agreement_term(id,tenant_id,revision_id,sort_order,term_level,title,content)
                VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(?),UUID_TO_BIN(?),1,1,'条款','正文')
                """, tenant.toString(), revision);

        mvc.perform(delete(API + "/" + draft).cookie(denied).with(csrf()).param("version", "0"))
                .andExpect(status().isForbidden());
        mvc.perform(delete(API + "/" + draft).cookie(authorized).with(csrf()).param("version", "1"))
                .andExpect(status().isConflict());
        mvc.perform(delete(API + "/" + effective).cookie(authorized).with(csrf()).param("version", "0"))
                .andExpect(status().isConflict());
        mvc.perform(delete(API + "/" + draft).cookie(authorized).with(csrf()).param("version", "0"))
                .andExpect(status().isNoContent());
        mvc.perform(get(API + "/" + draft).cookie(authorized)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agr_agreement_term WHERE tenant_id=UUID_TO_BIN(?) AND revision_id=UUID_TO_BIN(?)",
                Integer.class, tenant.toString(), revision)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agr_agreement_approval WHERE tenant_id=UUID_TO_BIN(?) AND agreement_id=UUID_TO_BIN(?)",
                Integer.class, tenant.toString(), draft.toString())).isZero();
    }

    @Test
    void referencesApplyBusinessDateAndEffectiveCustomerAndRecheckVersionAndLine() throws Exception {
        UUID tenant = tenant();
        UUID otherTenant = tenant();
        var admin = member(tenant);
        var ordinary = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        Cookie authorized = session(tenant, admin);
        Cookie denied = session(tenant, ordinary);
        UUID agreement = agreement(tenant, "TRIPARTITE", "REFERENCE", admin.account());
        UUID foreign = agreement(otherTenant, "TRIPARTITE", "REFERENCE", admin.account());
        UUID supplier = UUID.randomUUID(), firstCustomer = UUID.randomUUID(), otherCustomer = UUID.randomUUID();
        String revision = configureReference(tenant, agreement, supplier, firstCustomer);
        String foreignRevision = configureReference(otherTenant, foreign, supplier, firstCustomer);
        UUID line = referenceLine(tenant, revision, firstCustomer);
        UUID otherLine = referenceLine(tenant, revision, otherCustomer);
        referenceLine(otherTenant, foreignRevision, firstCustomer);

        String path = AgreementReferences.PATH;
        mvc.perform(get(path).cookie(authorized).param("side", "SALES")
                    .param("partnerId", firstCustomer.toString()).param("businessDate", "2026-12-01")
                    .param("pageSize", "1"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.rows[0].agreementId").value(agreement.toString()))
                .andExpect(jsonPath("$.rows[0].purchaseAmount").doesNotExist());
        mvc.perform(get(path).cookie(authorized).param("side", "SALES")
                    .param("partnerId", firstCustomer.toString()).param("businessDate", "2027-01-01"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get(path).cookie(denied).param("side", "SALES")
                    .param("partnerId", firstCustomer.toString()).param("businessDate", "2026-12-01"))
                .andExpect(status().isForbidden());

        var context = new VerifiedTenantContext(admin.account(), tenant, admin.memberId(), 1);
        var date = LocalDate.of(2026, 12, 31);
        var sales = new ReferenceQuery("SALES", firstCustomer, null, null, null, date, null, 1, 20);
        var purchase = new ReferenceQuery("PURCHASE", supplier, null, null, null, date, null, 1, 20);
        assertThat(references.require(context, agreement, 1, null, sales).lines())
                .singleElement().satisfies(row -> {
                    assertThat(row.get("lineKey")).isEqualTo(line.toString());
                    assertThat((BigDecimal) row.get("unitPrice")).isEqualByComparingTo("12");
                    assertThat(row).doesNotContainKeys("purchaseUnitPrice", "salesAmount");
                });
        assertThat(references.require(context, agreement, 1, otherLine, purchase).lines())
                .singleElement().satisfies(row -> assertThat((BigDecimal) row.get("unitPrice")).isEqualByComparingTo("7"));
        assertThatThrownBy(() -> references.require(context, agreement, 1, otherLine, sales))
                .isInstanceOf(Rejection.class).hasMessage("AGREEMENT_REFERENCE_UNAVAILABLE");
        assertThatThrownBy(() -> references.require(context, foreign, 1, null, sales))
                .isInstanceOf(Rejection.class).hasMessage("AGREEMENT_REFERENCE_UNAVAILABLE");
        assertThatThrownBy(() -> references.require(context, agreement, 2, null, sales))
                .isInstanceOf(Rejection.class).hasMessage("AGREEMENT_VERSION_CONFLICT");

        jdbc.update("UPDATE agr_agreement SET status='TERMINATED', termination_date='2026-12-31' WHERE id=UUID_TO_BIN(?)",
                agreement.toString());
        assertThat(references.effective(context, sales).total()).isZero();
        var beforeTermination = new ReferenceQuery("SALES", firstCustomer, null, null, null,
                date.minusDays(1), null, 1, 20);
        assertThat(references.effective(context, beforeTermination).total()).isEqualTo(1);
    }

    @Test
    void referenceRulesApplyToListCountAndDirectRecheckAndRevocation() throws Exception {
        UUID tenant = tenant();
        var admin = member(tenant);
        var user = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        UUID supplier = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID allowed = agreement(tenant, "PURCHASE", "RULE-ALLOW", admin.account());
        UUID excluded = agreement(tenant, "PURCHASE", "RULE-EXCLUDE", admin.account());
        configureReference(tenant, allowed, supplier, customer);
        configureReference(tenant, excluded, supplier, customer);
        var management = new RoleManagement.Context(admin.account(), tenant, admin.memberId());
        var role = roles.create(management, new RoleManagement.Create("agreement_reference", "协议引用", null, 100));
        UUID permission = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM access_permission WHERE code=?", String.class, AgreementReferences.PERMISSION));
        var grant = new DataGrantRules.Rule(DataGrantRules.SubjectType.ROLE_MEMBERS, Set.of(), Set.of(allowed),
                List.of(new DataGrantRules.Condition("agreementType", DataGrantRules.Operator.EQ, List.of("PURCHASE"))), false);
        var policy = new RolePermissionManagement.DataPolicy(permission, ScopeType.RULES,
                "supplychain.agreement", Set.of(), List.of(grant));
        rolePermissions.replaceAuthorization(management, role.id(), role.version(), Set.of(permission),
                Set.of(policy), "指定协议范围");
        var authority = subjectRoles.memberRoles(management, user.memberId());
        subjectRoles.replaceMemberRoles(management, user.memberId(), authority.authorityVersion(),
                Set.of(role.id()), "授予引用范围");

        Cookie session = session(tenant, user);
        mvc.perform(get(AgreementReferences.PATH).cookie(session).param("side", "PURCHASE")
                    .param("partnerId", supplier.toString()).param("businessDate", "2026-12-15"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.rows[0].agreementId").value(allowed.toString()));
        mvc.perform(get(API).cookie(session).param("agreementType", "PURCHASE")).andExpect(status().isForbidden());

        var context = new VerifiedTenantContext(user.account(), tenant, user.memberId(), 1);
        var criteria = new ReferenceQuery("PURCHASE", supplier, null, null, null,
                LocalDate.of(2026, 12, 15), null, 1, 20);
        assertThat(references.require(context, allowed, 1, null, criteria).agreement().get("agreementId"))
                .isEqualTo(allowed.toString());
        assertThatThrownBy(() -> references.require(context, excluded, 1, null, criteria))
                .isInstanceOf(Rejection.class).hasMessage("AGREEMENT_REFERENCE_UNAVAILABLE");

        var latest = subjectRoles.memberRoles(management, user.memberId());
        subjectRoles.replaceMemberRoles(management, user.memberId(), latest.authorityVersion(), Set.of(), "撤销引用范围");
        mvc.perform(get(AgreementReferences.PATH).cookie(session).param("side", "PURCHASE")
                    .param("partnerId", supplier.toString()).param("businessDate", "2026-12-15"))
                .andExpect(status().isForbidden());
    }

    private String configureReference(UUID tenant, UUID agreement, UUID supplier, UUID customer) {
        String revision = jdbc.queryForObject(
                "SELECT BIN_TO_UUID(current_revision_id) FROM agr_agreement WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",
                String.class, tenant.toString(), agreement.toString());
        jdbc.update("""
                UPDATE agr_agreement_revision SET supplier_id=UUID_TO_BIN(?), customer_id=UUID_TO_BIN(?),
                    effective_date='2026-12-01', expiry_date='2026-12-31'
                WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)
                """, supplier.toString(), customer.toString(), tenant.toString(), revision);
        return revision;
    }

    private UUID referenceLine(UUID tenant, String revision, UUID customer) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO agr_agreement_line(id,tenant_id,revision_id,line_key,sort_order,product_id,unit_id,
                    quantity,customer_id,purchase_unit_price,purchase_tax_rate,sales_unit_price,sales_tax_rate)
                VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?),1,UUID_TO_BIN(UUID()),UUID_TO_BIN(UUID()),
                    1,UUID_TO_BIN(?),7,0.13,12,0.13)
                """, id.toString(), tenant.toString(), revision, id.toString(), customer.toString());
        return id;
    }

    private UUID tenant() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'协议测试租户')", id.toString());
        return id;
    }

    private Member member(UUID tenant) {
        UUID account = UUID.randomUUID(), member = UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'协议测试成员','unused')",
                account.toString(), "agreement-" + account);
        jdbc.update("INSERT INTO tenant_member(id,tenant_id,account_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",
                member.toString(), tenant.toString(), account.toString());
        return new Member(account, member);
    }

    private Cookie session(UUID tenant, Member member) throws Exception {
        var selected = mvc.perform(post("/bff/tenants/current").with(authenticated(member.account().toString(), 0))
                .with(csrf()).contentType("application/json").content("{\"tenantId\":\"" + tenant + "\"}"))
                .andExpect(status().isOk()).andReturn();
        var cookie = selected.getResponse().getCookie("JSESSIONID");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private UUID agreement(UUID tenant, String type, String number, UUID actor) {
        String agreement = UUID.randomUUID().toString(), revision = UUID.randomUUID().toString();
        String owner = UUID.randomUUID().toString(), party = UUID.randomUUID().toString();
        String t = tenant.toString();
        jdbc.update("""
                INSERT INTO agr_agreement (id, tenant_id, agreement_no, agreement_type, status,
                    company_id, department_id, staff_id, revision_no, created_by, updated_by)
                VALUES (UUID_TO_BIN(?), UUID_TO_BIN(?), ?, ?, 'EFFECTIVE',
                    UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), 1, UUID_TO_BIN(?), UUID_TO_BIN(?))
                """, agreement, t, number, type, owner, owner, owner, actor.toString(), actor.toString());
        jdbc.update("""
                INSERT INTO agr_agreement_revision (id, tenant_id, agreement_id, revision_kind, revision_status,
                    revision_no, company_id, department_id, staff_id, counterparty_id, currency, local_currency)
                VALUES (UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), 'CREATE', 'EFFECTIVE', 1,
                    UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), 'CNY', 'CNY')
                """, revision, t, agreement, owner, owner, owner, party);
        jdbc.update("UPDATE agr_agreement SET current_revision_id=UUID_TO_BIN(?) WHERE tenant_id=UUID_TO_BIN(?) AND id=UUID_TO_BIN(?)",
                revision, t, agreement);
        jdbc.update("""
                INSERT INTO agr_agreement_approval (id, tenant_id, agreement_id, round_no, purpose, revision_id,
                    basis_version, applicant_id, result)
                VALUES (UUID_TO_BIN(UUID()), UUID_TO_BIN(?), UUID_TO_BIN(?), 1, 'CREATE',
                    UUID_TO_BIN(?), 0, UUID_TO_BIN(?), 'APPROVED')
                """, t, agreement, revision, actor.toString());
        return UUID.fromString(agreement);
    }

    private record Member(UUID account, UUID memberId) {}
}
