package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.appnexus.contracts.businessobject.BusinessObjects;
import com.appnexus.contracts.businessobject.BusinessObjects.Provider;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupReferences;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.masterdata.organization.OrganizationStructure;
import com.appnexus.platform.authorization.DataGrantRules;
import com.appnexus.platform.authorization.DataScopeAuthorization.ScopeType;
import com.appnexus.platform.authorization.RoleManagement;
import com.appnexus.platform.authorization.RolePermissionManagement;
import com.appnexus.platform.authorization.SubjectRoleManagement;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

/**
 * 核对 AccountingGroup 全栈能力（建树、移动、深度、启停历史、部门关联与默认唯一、组织删除保护、
 * 批量引用解析、X7 批量组织读取）、SupplyAgreement 字段级契约与本币/单位兼容性校验。
 */
@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureMockMvc
class AccountingGroupIntegrationTest extends DatabaseTestSupport {
    private static final String GROUP_API = "/api/master-data/accounting-groups";
    private static final String AGREEMENT_API = "/api/supply-agreements";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MyBatisPlatformAdministration administration;
    @Autowired RoleManagement roles;
    @Autowired RolePermissionManagement rolePermissions;
    @Autowired SubjectRoleManagement subjectRoles;
    @Autowired AccountingGroupReferences accountingGroupReferences;
    @Autowired MasterDataReferenceNames masterDataReferenceNames;
    @Autowired OrganizationStructure organizationStructure;
    @Autowired List<Provider> providers;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void fieldModelsCoverAllOwnedMysqlColumns() {
        verifyColumns("SupplyAgreement", List.of(
                "agr_agreement", "agr_agreement_revision", "agr_agreement_line",
                "agr_agreement_settlement", "agr_agreement_term", "agr_agreement_approval"));
        verifyColumns("AccountingGroup", List.of(
                "md_accounting_group", "md_accounting_group_department"));
    }

    @Test
    void accountingGroupCrudTreeDepartmentsReferencesAndDeletionGuardWorkEndToEnd() throws Exception {
        UUID ownerAcc = UUID.randomUUID(), otherAcc = UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(id, username, display_name, password_hash) VALUES(UUID_TO_BIN(?), ?, '测试账号', 'unused'),(UUID_TO_BIN(?), ?, '测试账号', 'unused')",
                ownerAcc.toString(), "ag-" + ownerAcc, otherAcc.toString(), "ag-" + otherAcc);
        administration.initializeAdministrator("admin-test");
        UUID admin = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class));
        UUID tenant = administration.createTenant(admin, UUID.randomUUID(), "核算组测试租户", ownerAcc).id();
        UUID ownerMember = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
                String.class, tenant.toString(), ownerAcc.toString()));
        administration.addMember(admin, tenant, otherAcc);

        // 验证新租户开通也会种子 LEGAL_ENTITY 与 ACCOUNTING 组织分类，且 V270 迁移后可查到 ACCOUNTING。
        UUID deptType = UUID.randomUUID(), acctType = jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM tenant_organization_type WHERE tenant_id=UUID_TO_BIN(?) AND code='ACCOUNTING'",
                UUID.class, tenant.toString());
        assertThat(acctType).isNotNull();
        jdbc.update("INSERT INTO tenant_organization_type(id, tenant_id, code, name) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'DEPT', '部门')",
                deptType.toString(), tenant.toString());

        UUID org1 = UUID.randomUUID(), org2 = UUID.randomUUID(), dept1 = UUID.randomUUID(), dept2 = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant_organization_unit(id, tenant_id, code, type_id, name, enabled) VALUES"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'ORG-1', UUID_TO_BIN(?), '核算一部', TRUE),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'ORG-2', UUID_TO_BIN(?), '核算二部', TRUE),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'DEP-1', UUID_TO_BIN(?), '业务一部', TRUE),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'DEP-2', UUID_TO_BIN(?), '业务二部', TRUE)",
                org1.toString(), tenant.toString(), acctType.toString(),
                org2.toString(), tenant.toString(), acctType.toString(),
                dept1.toString(), tenant.toString(), deptType.toString(),
                dept2.toString(), tenant.toString(), deptType.toString());

        // 验证 X7 批量按组织 UUID 查询接口。
        var ownerCtx = new VerifiedTenantContext(ownerAcc, tenant, ownerMember, 1);
        var x7Request = new MockHttpServletRequest();
        x7Request.setAttribute(VerifiedTenantContext.class.getName(), ownerCtx);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(x7Request));
        try {
            assertThat(organizationStructure.units(ownerCtx, Set.of(org1, dept1)))
                    .extracting(OrganizationStructure.Unit::code)
                    .containsExactlyInAnyOrder("ORG-1", "DEP-1");
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        Cookie session = session(tenant, ownerAcc);

        // 1. 新建 6 级树并验证第 7 级拒绝、成环拒绝。
        List<String> chainIds = new ArrayList<>();
        String parentId = null;
        for (int level = 1; level <= 6; level++) {
            var body = new LinkedHashMap<String, Object>();
            body.put("parentId", parentId);
            body.put("code", "AG-" + level);
            body.put("name", "核算组" + level + "级");
            body.put("organizationId", org1.toString());
            body.put("remarks", "层级测试");
            var created = mvc.perform(post(GROUP_API).cookie(session).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.depth").value(level))
                    .andReturn();
            parentId = json.readTree(created.getResponse().getContentAsString()).get("id").asString();
            chainIds.add(parentId);
        }
        String rootId = chainIds.get(0);
        String secondId = chainIds.get(1);
        String sixthId = chainIds.get(5);

        // 验证列表与详情在非空数据下通过 RecordAuditSource 审计投影与字段视图过滤正常返回。
        mvc.perform(get(GROUP_API).param("page", "1").param("size", "50").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.rows[0].code").value("AG-1"))
                .andExpect(jsonPath("$.rows[0].audit.createdAt").isNotEmpty());
        mvc.perform(get(GROUP_API + "/" + rootId).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(rootId))
                .andExpect(jsonPath("$.audit.createdAt").isNotEmpty());

        mvc.perform(post(GROUP_API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"parentId\":\"" + sixthId + "\",\"code\":\"AG-7\",\"name\":\"超深\",\"organizationId\":\"" + org1 + "\",\"remarks\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACCOUNTING_GROUP_DEPTH_EXCEEDED"));

        // 成环移动拒绝。
        mvc.perform(put(GROUP_API + "/" + rootId + "/parent").cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"parentId\":\"" + sixthId + "\",\"version\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACCOUNTING_GROUP_CYCLE"));

        // 有启用子节点时禁止停用父节点。
        mvc.perform(put(GROUP_API + "/" + rootId + "/status").cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"version\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNTING_GROUP_HAS_ENABLED_CHILDREN"));

        // 2. 创建独立节点并移动、停用、查看启停历史。
        var extraCreated = mvc.perform(post(GROUP_API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"parentId\":null,\"code\":\"AG-SOLO\",\"name\":\"独立核算组\",\"organizationId\":\"" + org2 + "\",\"remarks\":\"r\"}"))
                .andExpect(status().isOk()).andReturn();
        String soloId = json.readTree(extraCreated.getResponse().getContentAsString()).get("id").asString();

        mvc.perform(put(GROUP_API + "/" + soloId + "/departments").cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0,\"departments\":[{\"departmentId\":\"" + dept1 + "\",\"isDefault\":true}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        // 更换默认核算组到非叶子节点 rootId，验证 dept1 默认唯一切换且非叶子允许引用。
        mvc.perform(put(GROUP_API + "/" + rootId + "/departments").cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0,\"departments\":[{\"departmentId\":\"" + dept1 + "\",\"isDefault\":true}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));

        mvc.perform(get(GROUP_API + "/default-for-department").param("departmentId", dept1.toString()).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.option.id").value(rootId));

        // selectable 按部门筛选并将默认置顶。
        mvc.perform(get(GROUP_API + "/selectable").param("departmentId", dept1.toString()).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].id").value(rootId))
                .andExpect(jsonPath("$.rows[0].departmentDefault").value(true))
                .andExpect(jsonPath("$.rows[1].id").value(soloId));

        // 停用 soloId 后查看启停历史，再校验 MasterDataReferenceNames 分别返回 ACCOUNTING_GROUP 与忽略 ACTIVE_ACCOUNTING_GROUP。
        mvc.perform(put(GROUP_API + "/" + soloId + "/status").cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mvc.perform(get(GROUP_API + "/" + soloId + "/status-history").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.rows[0].beforeEnabled").value(true))
                .andExpect(jsonPath("$.rows[0].afterEnabled").value(false));

        var resolvedNames = masterDataReferenceNames.load(ownerCtx, List.of(
                new Key(MasterDataReferenceNames.ACCOUNTING_GROUP, soloId),
                new Key(MasterDataReferenceNames.ACTIVE_ACCOUNTING_GROUP, soloId),
                new Key(MasterDataReferenceNames.ACTIVE_ACCOUNTING_GROUP, rootId)));
        assertThat(resolvedNames.get(new Key(MasterDataReferenceNames.ACCOUNTING_GROUP, soloId))).isEqualTo("独立核算组");
        assertThat(resolvedNames.get(new Key(MasterDataReferenceNames.ACTIVE_ACCOUNTING_GROUP, soloId))).isNull();
        assertThat(resolvedNames.get(new Key(MasterDataReferenceNames.ACTIVE_ACCOUNTING_GROUP, rootId))).isEqualTo("核算组1级");

        // requireSelectable 拒绝停用、未关联 dept2、跨租户与不存在；被核算组或适用部门引用的组织不能删除。
        var request = new MockHttpServletRequest();
        request.setAttribute(VerifiedTenantContext.class.getName(), ownerCtx);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            assertThatThrownBy(() -> accountingGroupReferences.requireSelectable(ownerCtx, List.of(soloId), dept1.toString()))
                    .isInstanceOf(BusinessObjects.Rejection.class);
            assertThatThrownBy(() -> accountingGroupReferences.requireSelectable(ownerCtx, List.of(rootId), dept2.toString()))
                    .isInstanceOf(BusinessObjects.Rejection.class);
            accountingGroupReferences.requireSelectable(ownerCtx, List.of(secondId), null); // 合法非叶子允许不传部门校验

            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM md_accounting_group WHERE tenant_id=UUID_TO_BIN(?) AND organization_id=UUID_TO_BIN(?)",
                    Integer.class, tenant.toString(), org1.toString())).isPositive();
            mvc.perform(delete("/api/organization/units/" + org1).cookie(session).with(csrf()))
                    .andExpect(status().is4xxClientError());
            mvc.perform(delete("/api/organization/units/" + dept1).cookie(session).with(csrf()))
                    .andExpect(status().is4xxClientError());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void agreementValidatesAccountingGroupCurrencyChangeUnitCompatibilityAndRulesScope() throws Exception {
        UUID ownerAcc = UUID.randomUUID(), restrictedAcc = UUID.randomUUID();
        jdbc.update("INSERT INTO identity_account(id, username, display_name, password_hash) VALUES(UUID_TO_BIN(?), ?, '测试账号', 'unused'),(UUID_TO_BIN(?), ?, '测试账号', 'unused')",
                ownerAcc.toString(), "agr-" + ownerAcc, restrictedAcc.toString(), "agr-" + restrictedAcc);
        administration.initializeAdministrator("admin-test");
        UUID admin = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class));
        UUID tenant = administration.createTenant(admin, UUID.randomUUID(), "协议校验集成租户", ownerAcc).id();
        UUID ownerMember = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
                String.class, tenant.toString(), ownerAcc.toString()));
        administration.addMember(admin, tenant, restrictedAcc);
        UUID restrictedMember = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM tenant_member WHERE tenant_id=UUID_TO_BIN(?) AND account_id=UUID_TO_BIN(?)",
                String.class, tenant.toString(), restrictedAcc.toString()));

        // 创建法人组织、部门、核算组、人员、客商、商品（含 baseUnit）及两组不同量纲单位。
        UUID companyType = jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM tenant_organization_type WHERE tenant_id=UUID_TO_BIN(?) AND code='LEGAL_ENTITY'",
                UUID.class, tenant.toString());
        UUID deptType = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant_organization_type(id, tenant_id, code, name) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'DEPT', '部门')",
                deptType.toString(), tenant.toString());

        UUID company1 = UUID.randomUUID(), company2 = UUID.randomUUID(), dept1 = UUID.randomUUID(), dept2 = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant_organization_unit(id, tenant_id, code, type_id, name, enabled, local_currency) VALUES"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'C1', UUID_TO_BIN(?), '第一法人', TRUE, 'USD'),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'C2', UUID_TO_BIN(?), '第二法人', TRUE, 'CNY'),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'D1', UUID_TO_BIN(?), '第一部门', TRUE, NULL),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'D2', UUID_TO_BIN(?), '第二部门', TRUE, NULL)",
                company1.toString(), tenant.toString(), companyType.toString(),
                company2.toString(), tenant.toString(), companyType.toString(),
                dept1.toString(), tenant.toString(), deptType.toString(),
                dept2.toString(), tenant.toString(), deptType.toString());

        UUID staff = UUID.randomUUID();
        jdbc.update("INSERT INTO md_person(id, tenant_id, code, name) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'ST-1', '王业务')",
                staff.toString(), tenant.toString());
        jdbc.update("INSERT INTO tenant_person_organization(id, tenant_id, person_id, organization_id)"
                        + " VALUES(UUID_TO_BIN(UUID()), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?))",
                tenant.toString(), staff.toString(), dept1.toString());

        UUID partner = UUID.randomUUID();
        jdbc.update("INSERT INTO md_partner(id, tenant_id, code, name, enabled, partner_type) VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'SUP-1', '测试供应商', TRUE, 'SUPPLIER')",
                partner.toString(), tenant.toString());

        UUID countUnit = UUID.randomUUID(), lengthUnit = UUID.randomUUID();
        jdbc.update("INSERT INTO md_product_unit_group(tenant_id, code, name) VALUES(UUID_TO_BIN(?), 'COUNT', '计数'),(UUID_TO_BIN(?), 'LENGTH', '长度')",
                tenant.toString(), tenant.toString());
        jdbc.update("INSERT INTO md_product_unit(id, tenant_id, code, name, dimension_code, enabled) VALUES"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'PCS', '个', 'COUNT', TRUE),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 'MTR', '米', 'LENGTH', TRUE)",
                countUnit.toString(), tenant.toString(), lengthUnit.toString(), tenant.toString());

        UUID product = UUID.randomUUID();
        jdbc.update("INSERT INTO md_product_v1(id, tenant_id, code, name, base_unit_id, status, structure_state)"
                        + " VALUES(UUID_TO_BIN(?), UUID_TO_BIN(?), 'PRD-1', '钢材', UUID_TO_BIN(?), 'ENABLED', 'COMPLETE')",
                product.toString(), tenant.toString(), countUnit.toString());

        UUID linkedGroup = UUID.randomUUID(), unlinkedGroup = UUID.randomUUID();
        jdbc.update("INSERT INTO md_accounting_group(id, tenant_id, depth, code, name, organization_id, enabled) VALUES"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 1, 'AG-D1', '一部核算组', UUID_TO_BIN(?), TRUE),"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), 1, 'AG-D2', '二部核算组', UUID_TO_BIN(?), TRUE)",
                linkedGroup.toString(), tenant.toString(), dept1.toString(),
                unlinkedGroup.toString(), tenant.toString(), dept2.toString());
        jdbc.update("INSERT INTO md_accounting_group_department(id, tenant_id, accounting_group_id, department_id, is_default) VALUES"
                        + "(UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), UUID_TO_BIN(?), TRUE)",
                UUID.randomUUID().toString(), tenant.toString(), linkedGroup.toString(), dept1.toString());

        Cookie session = session(tenant, ownerAcc);

        // 1. 不兼容量纲单位（商品基础单位 COUNT，传 LENGTH 单位）在创建草稿时拒绝。
        var badUnitPayload = agreementPayload("AGR-BAD-U", company1, dept1, staff, linkedGroup, partner,
                product, lengthUnit, new BigDecimal("7.10"));
        mvc.perform(post(AGREEMENT_API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(badUnitPayload)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_UNIT_INCOMPATIBLE"));

        // 2. 未关联当前部门的核算组拒绝。
        var badGroupPayload = agreementPayload("AGR-BAD-G", company1, dept1, staff, unlinkedGroup, partner,
                product, countUnit, new BigDecimal("7.10"));
        mvc.perform(post(AGREEMENT_API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(badGroupPayload)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_REFERENCE_UNAVAILABLE"));

        // 3. 合法协议创建，列表与详情返回组织/人员/核算组真实名称。
        var goodPayload = agreementPayload("AGR-OK-1", company1, dept1, staff, linkedGroup, partner,
                product, countUnit, new BigDecimal("7.10"));
        var created = mvc.perform(post(AGREEMENT_API).cookie(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(goodPayload)))
                .andExpect(status().isCreated()).andReturn();
        String agreementId = json.readTree(created.getResponse().getContentAsString()).get("id").asString();

        mvc.perform(get(AGREEMENT_API + "/" + agreementId).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.header.companyName").value("第一法人"))
                .andExpect(jsonPath("$.header.departmentName").value("第一部门"))
                .andExpect(jsonPath("$.header.staffName").value("王业务"))
                .andExpect(jsonPath("$.working.header.accountingGroupName").value("一部核算组"))
                .andExpect(jsonPath("$.working.header.createdByName").isNotEmpty());

        // 4. R7 本币变更复核：法人组织本币由 USD 改为 CNY，未重存直接提交应返回 400。
        jdbc.update("UPDATE tenant_organization_unit SET local_currency='CNY' WHERE id=UUID_TO_BIN(?)", company1.toString());
        mvc.perform(post(AGREEMENT_API + "/" + agreementId + ":submit").cookie(session).with(csrf())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AGREEMENT_INVALID"));

        // 5. 校验 RULES 数据范围成员越权读取返回 403 AGREEMENT_ACCESS_DENIED。
        var roleMgmt = new RoleManagement.Context(ownerAcc, tenant, ownerMember);
        var role = roles.create(roleMgmt, new RoleManagement.Create("only_sales", "仅销售协议", null, 100));
        UUID readPermId = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM access_permission WHERE code='supplychain.agreement:list'", String.class));
        var rule = new DataGrantRules.Rule(DataGrantRules.SubjectType.ROLE_MEMBERS, Set.of(), Set.of(),
                List.of(new DataGrantRules.Condition("agreementType", DataGrantRules.Operator.EQ, List.of("SALES"))),
                false);
        var policy = new RolePermissionManagement.DataPolicy(readPermId, ScopeType.RULES,
                "supplychain.agreement", Set.of(), List.of(rule));
        rolePermissions.replaceAuthorization(roleMgmt, role.id(), role.version(), Set.of(readPermId),
                Set.of(policy), "仅销售协议范围");
        var authority = subjectRoles.memberRoles(roleMgmt, restrictedMember);
        subjectRoles.replaceMemberRoles(roleMgmt, restrictedMember, authority.authorityVersion(),
                Set.of(role.id()), "授予仅销售协议范围");

        Cookie restrictedSession = session(tenant, restrictedAcc);
        mvc.perform(get(AGREEMENT_API + "/" + agreementId).cookie(restrictedSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AGREEMENT_ACCESS_DENIED"));
    }

    private void verifyColumns(String objectType, List<String> tables) {
        Provider provider = providers.stream()
                .filter(p -> objectType.equals(p.descriptor().objectType()))
                .findFirst().orElseThrow();
        ObjectFieldModel model = provider.fieldModel().orElseThrow();
        Set<String> declared = model.fields().values().stream()
                .map(ObjectFieldModel.Field::source)
                .filter(s -> s.contains("."))
                .map(s -> s.split("，", 2)[0].trim())
                .collect(Collectors.toSet());
        for (String table : tables) {
            List<String> actual = jdbc.queryForList(
                    "SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=?",
                    String.class, table);
            assertThat(actual).as(table + " 物理列").isNotEmpty();
            for (String col : actual) {
                assertThat(declared).as(objectType + " 字段模型缺少物理列 " + table + "." + col)
                        .contains(table + "." + col);
            }
        }
    }

    private Map<String, Object> agreementPayload(String agreementNo, UUID companyId, UUID departmentId,
                                                 UUID staffId, UUID accountingGroupId, UUID partnerId,
                                                 UUID productId, UUID unitId, BigDecimal localRate) {
        var line = new LinkedHashMap<String, Object>();
        line.put("productId", productId.toString());
        line.put("unitId", unitId.toString());
        line.put("quantity", 10);
        line.put("purchaseUnitPrice", 100);
        line.put("purchaseTaxRate", 0.13);

        var draft = new LinkedHashMap<String, Object>();
        draft.put("agreementNo", agreementNo);
        draft.put("agreementType", "PURCHASE");
        draft.put("companyId", companyId.toString());
        draft.put("departmentId", departmentId.toString());
        draft.put("staffId", staffId.toString());
        draft.put("accountingGroupId", accountingGroupId.toString());
        draft.put("counterpartyId", partnerId.toString());
        draft.put("supplierId", partnerId.toString());
        draft.put("effectiveDate", LocalDate.of(2026, 12, 1).toString());
        draft.put("expiryDate", LocalDate.of(2026, 12, 31).toString());
        draft.put("currency", "EUR");
        draft.put("localRate", localRate);
        draft.put("lines", List.of(line));
        draft.put("settlements", List.of(Map.of("side", "PURCHASE", "timing", "AFTER_DELIVERY",
                "paymentMethod", "WIRE_TRANSFER", "dueDateBasis", "DELIVERY_DATE", "ratio", 1)));
        draft.put("terms", List.of());
        return draft;
    }

    private Cookie session(UUID tenant, UUID account) throws Exception {
        var selected = mvc.perform(post("/bff/tenants/current").with(authenticated(account.toString(), 0))
                        .with(csrf()).contentType("application/json").content("{\"tenantId\":\"" + tenant + "\"}"))
                .andExpect(status().isOk()).andReturn();
        var cookie = selected.getResponse().getCookie("JSESSIONID");
        assertThat(cookie).isNotNull();
        return cookie;
    }
}
