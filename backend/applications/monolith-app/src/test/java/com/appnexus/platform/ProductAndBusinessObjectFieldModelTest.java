package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.appnexus.contracts.businessobject.BusinessObjects.Provider;
import com.appnexus.platform.persistence.organization.OrganizationAdministratorBootstrap;
import com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/** 在真实迁移数据库和完整 HTTP 链上双向核对 Product 与 BusinessObject 的字段模型及越界拒绝。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class ProductAndBusinessObjectFieldModelTest extends DatabaseTestSupport {
    private static final List<String> PRODUCT_TABLES = List.of(
            "md_product", "md_product_v1", "md_product_v1_attribute_value", "md_product_v1_attribute_choice",
            "md_product_v1_change", "md_product_specification", "md_product_spec_value", "md_product_spec_choice",
            "md_product_sku", "md_product_component", "md_product_image", "md_product_structure_request");
    private static final List<String> BUSINESS_OBJECT_TABLES = List.of(
            "business_object_type", "business_object_tenant_grant", "business_object_configuration",
            "business_object_configuration_version", "business_object_resolution", "business_object_audit",
            "business_object_entry_control_audit", "business_object_page_relationships",
            "business_object_extension", "business_object_extension_value", "business_object_link_run",
            "business_object_creation_plan", "business_object_operation_plan",
            "business_object_action_job", "business_object_action_batch");

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired List<Provider> providers;
    @Autowired MyBatisPlatformAdministration administration;
    @Autowired OrganizationAdministratorBootstrap bootstrap;

    /** 验证全仓全部已装配对象均已登记字段模型，且 Product 与 BusinessObject 逐表逐列双向一致并拦截越界写入。 */
    @Test
    void productAndBusinessObjectEnforceDeclaredFieldModels() throws Exception {
        // 1. 全量已装配对象必须全部声明 fieldModel，不再存在未注册对象。
        var missing = providers.stream()
                .filter(p -> p.fieldModel().isEmpty())
                .map(p -> p.descriptor().objectType())
                .toList();
        assertThat(missing).as("不应存在未注册 fieldModel 的业务对象").isEmpty();

        // 2. 双向核对 Product（12 张表）与 BusinessObject（15 张表）的 MySQL 实际列与操作集合。
        verifyObjectTables("Product", PRODUCT_TABLES);
        verifyObjectTables("BusinessObject", BUSINESS_OBJECT_TABLES);

        // 3. 真实平台管理员与租户管理员会话下的正反向 HTTP 验真。
        administration.initializeAdministrator("admin-test");
        UUID admin = UUID.fromString(jdbc.queryForObject(
                "SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'", String.class));
        UUID owner = UUID.randomUUID();
        UUID tenant = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),'字段收尾验收租户')", tenant.toString());
        jdbc.update("INSERT INTO identity_account(id,username,display_name,password_hash) VALUES(UUID_TO_BIN(?),?,'字段验收','unused')",
                owner.toString(), "fm-" + owner);
        jdbc.update("INSERT INTO tenant_member(id,tenant_id,account_id) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),UUID_TO_BIN(?))",
                member.toString(), tenant.toString(), owner.toString());
        bootstrap.initialize(tenant, member);

        var orgType = UUID.randomUUID();
        var orgUnit = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant_organization_type(tenant_id,id,code,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'FM','验收类型')",
                tenant.toString(), orgType.toString());
        jdbc.update("INSERT INTO tenant_organization_unit(tenant_id,id,code,type_id,name) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),'FM-ORG',UUID_TO_BIN(?),'验收组织')",
                tenant.toString(), orgUnit.toString(), orgType.toString());

        var tenantCookie = mvc.perform(post("/bff/tenants/current").with(authenticated(owner.toString(), 0)).with(csrf())
                        .contentType("application/json").content(json.writeValueAsString(Map.of("tenantId", tenant.toString()))))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("JSESSIONID");

        // 平台目录返回 Product 与 BusinessObject 的完整 fieldModel 与治理摘要，不暴露租户配置摘要；越界 state 请求返回 400 且不改状态。
        mvc.perform(get("/bff/platform/business-objects").with(authenticated(admin.toString(), 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].fieldModel.fields").isNotEmpty())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].capabilities").isNotEmpty())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].governanceSummary.totalEntryCount").isNotEmpty())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].configurationSummary").isEmpty())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='BusinessObject')].fieldModel.fields").isNotEmpty());

        mvc.perform(put("/bff/platform/business-objects/Product/state").with(authenticated(admin.toString(), 0)).with(csrf())
                        .contentType("application/json")
                        .content("{\"revision\":0,\"enabled\":true,\"tenantId\":\"" + tenant + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject(
                "SELECT COALESCE(MAX(enabled),FALSE) FROM business_object_type WHERE object_type='Product'", Boolean.class))
                .isFalse();

        // 合法激活（若尚未激活）并授权可配置业务对象（Warehouse），验证租户配置写入同样拦截越界字段。
        var catalogJson = mvc.perform(get("/bff/platform/business-objects").with(authenticated(admin.toString(), 0)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var warehouseNode = java.util.stream.StreamSupport.stream(json.readTree(catalogJson).spliterator(), false)
                .filter(node -> "Warehouse".equals(node.path("descriptor").path("objectType").asString()))
                .findFirst().orElseThrow();
        if (!warehouseNode.path("enabled").asBoolean()) {
            mvc.perform(put("/bff/platform/business-objects/Warehouse/state").with(authenticated(admin.toString(), 0)).with(csrf())
                            .contentType("application/json")
                            .content("{\"revision\":" + warehouseNode.path("revision").asLong() + ",\"enabled\":true}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(put("/bff/platform/business-objects/Warehouse/grants/" + tenant).with(authenticated(admin.toString(), 0)).with(csrf())
                        .contentType("application/json").content("{\"revision\":0,\"enabled\":true}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/business-objects").cookie(tenantCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Warehouse')].fieldModel").isEmpty());
        mvc.perform(put("/api/business-objects/Warehouse/configuration").cookie(tenantCookie).with(csrf())
                        .contentType("application/json")
                        .content("{\"revision\":-1,\"bindings\":[],\"tenantId\":\"" + tenant + "\"}"))
                .andExpect(status().isBadRequest());

        // 模拟对象降级后仍保留的有效授权。平台可回收，租户不得借旧行使用任何配置入口。
        jdbc.update("INSERT INTO business_object_tenant_grant(tenant_id,object_type,enabled) VALUES(?, 'ProductCategory',TRUE)",
                tenant.toString());
        for (String entry : List.of("configuration", "readiness", "studio", "creation-plan", "operation-plans")) {
            mvc.perform(get("/api/business-objects/ProductCategory/" + entry).cookie(tenantCookie))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE"));
        }
        mvc.perform(put("/bff/platform/business-objects/ProductCategory/grants/" + tenant)
                        .with(authenticated(admin.toString(), 0)).with(csrf()).contentType("application/json")
                        .content("{\"revision\":0,\"enabled\":false}"))
                .andExpect(status().isOk());
        verifyConfigurationRelease(admin, tenant, owner, tenantCookie);

        // Product 越界创建请求（提交未声明的 status 与 tenantId）在 DTO 绑定前即被拦截，数据库零写入。
        mvc.perform(post("/api/master-data/product").cookie(tenantCookie).with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of(
                                "code", "FM-BAD-1",
                                "name", "越界商品",
                                "organizationId", orgUnit.toString(),
                                "status", "ENABLED"))))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM md_product_v1 WHERE tenant_id=UUID_TO_BIN(?) AND code='FM-BAD-1'",
                Integer.class, tenant.toString())).isZero();

        // Product 合法创建与详情读取经过 OperationFieldResponseAdvice 投影且保留 organizationName 与 audit，不泄露 tenantId。
        var created = mvc.perform(post("/api/master-data/product").cookie(tenantCookie).with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of(
                                "code", "FM-OK-1",
                                "name", "字段模型验收商品",
                                "organizationId", orgUnit.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FM-OK-1"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.tenantId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String productId = json.readTree(created).get("id").asString();
        mvc.perform(get("/api/master-data/product/" + productId).cookie(tenantCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(productId))
                .andExpect(jsonPath("$.organizationName").value("验收组织"))
                .andExpect(jsonPath("$.audit.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.tenantId").doesNotExist());
    }

    /** 通过真实授权和事务验证发布拒绝、联合回滚、不可变历史、审计主体和撤权。 */
    private void verifyConfigurationRelease(UUID admin, UUID tenant, UUID owner,
            jakarta.servlet.http.Cookie cookie) throws Exception {
        String platform = "/bff/platform/business-objects/Product";
        String path = "/api/business-objects/Product";
        String grants = platform + "/grants";
        String draft = path + "/configuration";
        var binding = Map.of("id", UUID.randomUUID().toString(), "name", "商品查询",
                "operationCode", "read", "operationId", "Product.read", "service", "BUSINESS",
                "definitionVersion", 0, "conditions", List.of());
        String body = json.writeValueAsString(Map.of("revision", -1, "bindings", List.of(binding)));
        mvc.perform(get(draft).cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(put(grants + "/" + tenant).with(authenticated(admin.toString(), 0)).with(csrf())
                .contentType("application/json").content("{\"revision\":0,\"enabled\":true}"))
                .andExpect(status().isOk());
        mvc.perform(get("/bff/platform/business-objects").with(authenticated(admin.toString(), 0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].governanceSummary.grantCount").value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.greaterThanOrEqualTo(1))));
        mvc.perform(get("/api/business-objects").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].governanceSummary").isEmpty())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].configurationSummary.status").value(org.hamcrest.Matchers.contains("UNCONFIGURED")));
        mvc.perform(get(grants).with(authenticated(admin.toString(), 0))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].audit.createdBy").value(admin.toString()))
                .andExpect(jsonPath("$[0].audit.updatedAt").isNotEmpty());
        // 停用期间允许准备草稿；联合发布失败必须连同本次草稿写入一起回滚。
        mvc.perform(put(path + "/release").cookie(cookie).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUSINESS_OBJECT_TYPE_DISABLED"));
        mvc.perform(get(draft).cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(-1));
        mvc.perform(put(draft).cookie(cookie).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isOk());
        mvc.perform(get("/api/business-objects").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].configurationSummary.status").value(org.hamcrest.Matchers.contains("DRAFT_PENDING")))
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].configurationSummary.hasDraftChanges").value(org.hamcrest.Matchers.contains(true)));
        mvc.perform(post(draft + ":publish").cookie(cookie).with(csrf()).contentType("application/json")
                .content("{\"revision\":0}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BUSINESS_OBJECT_TYPE_DISABLED"));
        mvc.perform(put(platform + "/state").with(authenticated(admin.toString(), 0)).with(csrf())
                .contentType("application/json").content("{\"revision\":0,\"enabled\":true}"))
                .andExpect(status().isOk());
        mvc.perform(post(draft + ":publish").cookie(cookie).with(csrf()).contentType("application/json")
                .content("{\"revision\":0}")).andExpect(status().isOk());
        mvc.perform(get("/api/business-objects").cookie(cookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].configurationSummary.status").value(org.hamcrest.Matchers.contains("CONFIGURED")))
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].configurationSummary.publishedVersion").value(org.hamcrest.Matchers.contains(1)))
                .andExpect(jsonPath("$[?(@.descriptor.objectType=='Product')].configurationSummary.hasDraftChanges").value(org.hamcrest.Matchers.contains(false)));
        mvc.perform(post(draft + ":publish").cookie(cookie).with(csrf()).contentType("application/json")
                .content("{\"revision\":0}")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BUSINESS_OBJECT_VERSION_CONFLICT"));
        mvc.perform(get(draft).cookie(cookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedVersion").value(1))
                .andExpect(jsonPath("$.audit.createdBy").value(owner.toString()))
                .andExpect(jsonPath("$.publishedHistory.length()").value(1))
                .andExpect(jsonPath("$.publishedHistory[0].audit.createdBy").value(owner.toString()))
                .andExpect(jsonPath("$.publishedHistory[0].audit.updatedBy").value(owner.toString()))
                .andExpect(jsonPath("$.publishedHistory[0].audit.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.publishedHistory[0].audit.updatedAt").isNotEmpty());
        mvc.perform(put(grants + "/" + tenant).with(authenticated(admin.toString(), 0)).with(csrf())
                .contentType("application/json").content("{\"revision\":0,\"enabled\":false}"))
                .andExpect(status().isOk());
        mvc.perform(get(draft).cookie(cookie)).andExpect(status().isForbidden());
    }

    private void verifyObjectTables(String objectType, List<String> tables) {
        var provider = providers.stream()
                .filter(p -> p.descriptor().objectType().equals(objectType))
                .findFirst().orElseThrow();
        var model = provider.fieldModel().orElseThrow();
        assertThat(model.operations().keySet())
                .as(objectType + " 操作集合必须与 Descriptor 完全一致")
                .containsExactlyInAnyOrderElementsOf(
                        provider.descriptor().operations().stream().map(op -> op.operationCode()).toList());
        for (String table : tables) {
            var expectedColumns = jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name=?",
                    String.class, table);
            assertThat(expectedColumns).as("表 " + table + " 应存在").isNotEmpty();
            var declaredColumns = model.fields().values().stream()
                    .map(field -> field.source())
                    .filter(source -> source.startsWith(table + ".") && source.contains("，"))
                    .map(source -> source.substring(table.length() + 1, source.indexOf('，')))
                    .collect(Collectors.toSet());
            assertThat(declaredColumns)
                    .as(objectType + " 的表 " + table + " 列必须双向完全对账")
                    .containsExactlyInAnyOrderElementsOf(expectedColumns);
        }
    }
}
