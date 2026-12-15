package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

/** 在隔离 MySQL 和会话容器中验证协议草稿的新建、保存、金额计算与授权边界。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class SupplyAgreementWriteIntegrationTest extends DatabaseTestSupport {
    private static final String API = "/api/supply-agreements";
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired com.appnexus.platform.persistence.organization.OrganizationAdministratorBootstrap bootstrap;

    @Test
    void createComputesServerAmountsAndPersistsWholeDraftInOneTransaction() throws Exception {
        UUID tenant = tenant();
        var admin = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        Cookie session = session(tenant, admin);
        var fixture = new Fixture(tenant, admin.account());

        var created = mvc.perform(post(API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fixture.purchase())))
                .andExpect(status().isCreated()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").asString();
        assertThat(created.getResponse().getHeader("Location")).endsWith("/" + id);

        mvc.perform(get(API + "/" + id).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.header.agreementNo").value("WRITE-PURCHASE"))
                .andExpect(jsonPath("$.header.status").value("DRAFT"))
                .andExpect(jsonPath("$.working.header.localCurrency").value("CNY"))
                .andExpect(jsonPath("$.working.header.localRate").value(1))
                .andExpect(jsonPath("$.working.header.report1Currency").value("USD"))
                .andExpect(jsonPath("$.working.header.purchaseAmount").value(113.00))
                .andExpect(jsonPath("$.working.header.purchaseLocalAmount").value(113.00))
                .andExpect(jsonPath("$.working.header.purchaseReport1Amount").value(15.82))
                .andExpect(jsonPath("$.working.lines[0].purchaseAmountInclTax").doesNotExist())
                .andExpect(jsonPath("$.working.settlements[0].amount").value(113.00))
                .andExpect(jsonPath("$.working.settlements[0].report1Amount").value(15.82))
                .andExpect(jsonPath("$.working.terms[0].title").value("交付条款"));

        assertThat(jdbc.queryForObject("SELECT created_by IS NOT NULL AND updated_by IS NOT NULL FROM agr_agreement"
                + " WHERE id=UUID_TO_BIN(?)", Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agr_agreement_line WHERE revision_id IN"
                + " (SELECT id FROM agr_agreement_revision WHERE agreement_id=UUID_TO_BIN(?))", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void updateReplacesWorkingRevisionAndRejectsStaleVersionAndImmutableIdentity() throws Exception {
        UUID tenant = tenant();
        var admin = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        Cookie session = session(tenant, admin);
        var fixture = new Fixture(tenant, admin.account());

        var created = mvc.perform(post(API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fixture.purchase())))
                .andExpect(status().isCreated()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").asString();

        var changed = fixture.purchase();
        changed.put("remark", "第二次保存");
        changed.put("lines", List.of(Map.of("productId", fixture.product.toString(), "unitId", fixture.unit.toString(),
                "quantity", 3, "purchaseUnitPrice", 10, "purchaseTaxRate", 0.13)));
        mvc.perform(put(API + "/" + id).cookie(session).with(csrf()).param("version", "0")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(changed)))
                .andExpect(status().isNoContent());
        mvc.perform(get(API + "/" + id).cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.header.version").value(1))
                .andExpect(jsonPath("$.working.header.purchaseAmount").value(30.00))
                .andExpect(jsonPath("$.working.header.remark").value("第二次保存"))
                .andExpect(jsonPath("$.working.settlements[0].amount").value(30.00))
                .andExpect(jsonPath("$.working.lines").isNotEmpty());

        mvc.perform(put(API + "/" + id).cookie(session).with(csrf()).param("version", "0")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(changed)))
                .andExpect(status().isConflict());

        var renamed = fixture.purchase();
        renamed.put("agreementNo", "WRITE-RENAMED");
        mvc.perform(put(API + "/" + id).cookie(session).with(csrf()).param("version", "1")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(renamed)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void writesRejectUnprivilegedMembersAndInvalidReferencesAndUnconfiguredLocalCurrency() throws Exception {
        UUID tenant = tenant();
        var admin = member(tenant);
        var ordinary = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        Cookie authorized = session(tenant, admin), denied = session(tenant, ordinary);
        var fixture = new Fixture(tenant, admin.account());

        mvc.perform(post(API).cookie(denied).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fixture.purchase())))
                .andExpect(status().isForbidden());

        var noLocalCurrency = fixture.purchase();
        noLocalCurrency.put("companyId", fixture.companyWithoutCurrency.toString());
        mvc.perform(post(API).cookie(authorized).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(noLocalCurrency)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_LOCAL_CURRENCY_UNCONFIGURED"));

        var notLegalEntity = fixture.purchase();
        notLegalEntity.put("companyId", fixture.department.toString());
        mvc.perform(post(API).cookie(authorized).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(notLegalEntity)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_LEGAL_ENTITY_REQUIRED"));

        var unknownProduct = fixture.purchase();
        unknownProduct.put("lines", List.of(Map.of("productId", UUID.randomUUID().toString(),
                "unitId", fixture.unit.toString(), "quantity", 1, "purchaseUnitPrice", 10, "purchaseTaxRate", 0.13)));
        mvc.perform(post(API).cookie(authorized).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(unknownProduct)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_REFERENCE_UNAVAILABLE"));

        var wrongStaff = fixture.purchase();
        wrongStaff.put("staffId", UUID.randomUUID().toString());
        mvc.perform(post(API).cookie(authorized).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(wrongStaff)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_REFERENCE_UNAVAILABLE"));

        var wrongType = fixture.purchase();
        wrongType.put("agreementType", "SALES");
        mvc.perform(post(API).cookie(authorized).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(wrongType)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_PARTY_TYPE_INVALID"));

        // 所有失败写入都不得留下协议头或修订。
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agr_agreement WHERE tenant_id=UUID_TO_BIN(?)",
                Integer.class, tenant.toString())).isZero();
    }

    @Test
    void duplicatedAgreementNumberIsRejectedAndCrossTenantTargetIsDenied() throws Exception {
        UUID tenant = tenant();
        UUID otherTenant = tenant();
        var admin = member(tenant);
        bootstrap.initialize(tenant, admin.memberId());
        Cookie session = session(tenant, admin);
        var fixture = new Fixture(tenant, admin.account());

        mvc.perform(post(API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fixture.purchase())))
                .andExpect(status().isCreated());
        mvc.perform(post(API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(fixture.purchase())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AGREEMENT_NO_DUPLICATED"));

        var foreign = fixture.purchase();
        foreign.put("agreementNo", "WRITE-FOREIGN");
        foreign.put("companyId", new Fixture(otherTenant, admin.account()).company.toString());
        mvc.perform(post(API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(foreign)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_LEGAL_ENTITY_REQUIRED"));
    }

    /** 构造一份可通过引用与组织校验的真实协议草稿输入。 */
    private final class Fixture {
        private final UUID tenant;
        private final UUID company;
        private final UUID companyWithoutCurrency;
        private final UUID department;
        private final UUID staff;
        private final UUID counterparty;
        private final UUID supplier;
        private final UUID product;
        private final UUID unit;

        Fixture(UUID tenant, UUID actor) {
            this.tenant = tenant;
            String t = tenant.toString();
            String business = type(t, "BUSINESS", "业务组织");
            String legal = type(t, "LEGAL_ENTITY", "法人组织");
            this.company = unit(t, legal, "CNY");
            this.companyWithoutCurrency = unit(t, legal, null);
            this.department = unit(t, business, null);
            this.staff = person(t);
            jdbc.update("INSERT INTO tenant_person_organization(id,tenant_id,person_id,organization_id)"
                    + " VALUES(UUID_TO_BIN(UUID()),UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",
                    t, staff.toString(), department.toString());
            this.counterparty = partner(t, "WRITE-PARTY", "PARTNER");
            this.supplier = partner(t, "WRITE-SUPPLIER", "SUPPLIER");
            this.product = product(t);
            this.unit = productUnit(t);
            jdbc.update("INSERT INTO tenant_parameter(tenant_id,parameter_key,parameter_value,version,updated_by)"
                    + " VALUES(UUID_TO_BIN(?),'accounting.report-currency-1','USD',0,UUID_TO_BIN(?))",
                    t, actor.toString());
        }

        private String type(String tenant, String code, String name) {
            String id = UUID.randomUUID().toString();
            jdbc.update("INSERT INTO tenant_organization_type(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?)",
                    tenant, id, code, name);
            return id;
        }

        private UUID unit(String tenant, String typeId, String localCurrency) {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO tenant_organization_unit(tenant_id,id,code,type_id,name,local_currency)"
                            + " VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,UUID_TO_BIN(?),?,?)",
                    tenant, id.toString(), "U-" + id.toString().substring(0, 8), typeId, "组织-" + id.toString().substring(0, 4),
                    localCurrency);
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
            jdbc.update("INSERT INTO md_product_v1(id,tenant_id,code,name,status,structure_state) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,'ENABLED','COMPLETE')",
                    id.toString(), tenant, "PRD-" + id.toString().substring(0, 6), "协议商品");
            return id;
        }

        private UUID productUnit(String tenant) {
            UUID id = UUID.randomUUID();
            jdbc.update("INSERT INTO md_product_unit_group(tenant_id,code,name) VALUES(UUID_TO_BIN(?),'COUNT','计数')"
                    + " ON DUPLICATE KEY UPDATE name=name", tenant);
            jdbc.update("INSERT INTO md_product_unit(id,tenant_id,code,name,dimension_code) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,'COUNT')",
                    id.toString(), tenant, "UNIT-" + id.toString().substring(0, 6), "件");
            return id;
        }

        /** 采购协议草稿：数量 2、含税单价 56.50、税率 13%，本币与原币相同，报告币为美元。 */
        Map<String, Object> purchase() {
            var draft = new java.util.LinkedHashMap<String, Object>();
            draft.put("agreementNo", "WRITE-PURCHASE");
            draft.put("agreementType", "PURCHASE");
            draft.put("companyId", company.toString());
            draft.put("departmentId", department.toString());
            draft.put("staffId", staff.toString());
            draft.put("counterpartyId", counterparty.toString());
            draft.put("supplierId", supplier.toString());
            draft.put("effectiveDate", LocalDate.of(2026, 12, 1).toString());
            draft.put("expiryDate", LocalDate.of(2027, 11, 30).toString());
            draft.put("currency", "CNY");
            draft.put("localRate", new BigDecimal("7.000000"));
            draft.put("report1Rate", new BigDecimal("0.140000"));
            draft.put("lines", List.of(Map.of("productId", product.toString(), "unitId", unit.toString(),
                    "quantity", 2, "purchaseUnitPrice", 56.50, "purchaseTaxRate", 0.13)));
            draft.put("settlements", List.of(Map.of("side", "PURCHASE", "timing", "AFTER_DELIVERY",
                    "paymentMethod", "WIRE_TRANSFER", "dueDateBasis", "DELIVERY_DATE", "ratio", 1)));
            draft.put("terms", List.of(Map.of("termLevel", 1, "title", "交付条款", "content", "按合同约定交付")));
            return draft;
        }
    }

    private UUID tenant() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'协议写入测试租户')", id.toString());
        return id;
    }

    private Member member(UUID tenant) {
        UUID account = UUID.randomUUID(), member = UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'协议写入成员','unused')",
                account.toString(), "agreement-write-" + account);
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

    private record Member(UUID account, UUID memberId) {}
}
