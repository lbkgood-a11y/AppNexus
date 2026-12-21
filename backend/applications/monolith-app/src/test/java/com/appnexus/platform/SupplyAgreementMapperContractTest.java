package com.appnexus.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.platform.persistence.ScopedQueryLanguageDriver;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.SupplyAgreementDeclaration;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementApprovalMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementDraftDeletionMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementLifecycleMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementQueryMapper;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.Filter;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

class SupplyAgreementMapperContractTest {
    @Test
    void listAndCountBindTheSameTenantRulesAndBusinessFilters() {
        var configuration = new Configuration();
        configuration.setDefaultScriptingLanguage(ScopedQueryLanguageDriver.class);
        configuration.addMapper(AgreementQueryMapper.class);
        configuration.addMapper(AgreementDraftDeletionMapper.class);
        var filter = new Filter("PURCHASE", "DRAFT", null, "%_literal", UUID.randomUUID(), UUID.randomUUID(),
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 2, 20, "agreementNo");
        var input = Map.of("tenant", UUID.randomUUID().toString(), "filter", filter,
                "access", new Predicate(" AND a.agreement_type = ?", List.of("PURCHASE")), "offset", filter.offset());
        var namespace = AgreementQueryMapper.class.getName() + ".";
        var list = configuration.getMappedStatement(namespace + "list").getBoundSql(input);
        var count = configuration.getMappedStatement(namespace + "count").getBoundSql(input);
        for (var sql : List.of(list, count)) {
            assertThat(sql.getSql()).contains("tenant_id = UUID_TO_BIN(?)", "a.agreement_type = ?", "LOCATE(?,")
                    .doesNotContain("/*appnexus-bind:", "%_literal");
            assertThat(sql.getParameterMappings()).extracting(mapping -> mapping.getProperty())
                    .contains("tenant", "access.parameters[0]", "counterpartyKey", "companyKey");
            assertThat(sql.getAdditionalParameter("counterpartyKey")).isEqualTo(filter.counterpartyId().toString());
        }
        assertThat(list.getSql()).contains("a.agreement_no ASC").contains("LIMIT ? OFFSET ?");
        assertThat(count.getSql()).doesNotContain("LIMIT");
    }

    @Test
    void managementOperationsDeclareAllThreePagesAndReferenceIsIndependent() {
        var descriptor = new SupplyAgreementDeclaration(() -> null).descriptor();
        assertThat(descriptor.objectType()).isEqualTo("SupplyAgreement");
        assertThat(descriptor.version()).isEqualTo(4);
        assertThat(descriptor.operations()).extracting(operation -> operation.operationCode())
                .containsExactly("list", "create", "update", "delete", "reference", "submit", "change",
                        "discardChange", "submitChange", "terminate", "expire");
        var reference = descriptor.operations().get(4);
        assertThat(reference.permissionCode()).isEqualTo("supplychain.agreement:reference");
        assertThat(reference.pageOperation()).isNull();
        var expire = descriptor.operations().get(10);
        assertThat(expire.permissionCode()).isEqualTo("system.supplychain.agreement.expire");
        assertThat(expire.pageOperation()).isNull();
        assertThat(expire.interaction().trigger()).isEqualTo(
                com.appnexus.contracts.businessobject.InteractionContract.Trigger.SCHEDULE);
        assertThat(descriptor.codingFields()).singleElement().satisfies(field -> {
            assertThat(field.field()).isEqualTo("agreementNo");
            assertThat(field.operationCode()).isEqualTo("create");
            assertThat(field.maxLength()).isEqualTo(64);
        });
        var expected = List.of("supply-chain/purchase-agreements", "supply-chain/sales-agreements",
                "supply-chain/tripartite-agreements");
        for (var operation : descriptor.operations()) {
            if (operation.pageOperation() == null) {
                assertThat(operation.aliases()).isEmpty();
                continue;
            }
            var aliases = operation.aliases().stream().map(alias -> alias.pageOperation().pageKey()).toList();
            assertThat(aliases).containsAll(expected.stream()
                    .filter(key -> !key.equals(operation.pageOperation().pageKey())).toList());
            assertThat(aliases).allMatch(expected::contains);
        }
    }

    @Test
    void approvalOperationsDeclareOneWorkflowCapabilityPerPurposeAndNoOtherCapability() {
        var descriptor = new SupplyAgreementDeclaration(() -> null).descriptor();
        var approvals = descriptor.operations().stream()
                .filter(operation -> operation.approval() != null).toList();
        assertThat(approvals).extracting(operation -> operation.operationCode())
                .containsExactly("submit", "submitChange", "terminate");
        assertThat(approvals).extracting(operation -> operation.approval().purpose())
                .containsExactly("create", "change", "termination");
        assertThat(approvals).extracting(operation -> operation.approval().entry())
                .containsExactly("supplyAgreementApproval", "supplyAgreementChangeApproval",
                        "supplyAgreementTerminationApproval");
        for (var operation : approvals) {
            assertThat(operation.approval().outcomes()).containsExactlyInAnyOrder("APPROVED", "REJECTED", "WITHDRAWN");
            assertThat(operation.approval().accountOnlyApproval()).isFalse();
            assertThat(operation.interaction().capabilities()).singleElement().satisfies(capability -> {
                assertThat(capability.fields().getFirst().key()).isEqualTo("agreementNo");
                assertThat(capability.fields()).extracting(field -> field.key()).doesNotHaveDuplicates();
            });
        }
        assertThat(descriptor.operations()).filteredOn(operation -> operation.approval() == null)
                .allSatisfy(operation -> assertThat(operation.interaction().capabilities()).isEmpty());
        // 条件绑定和审批契约字段都必须同时登记在数据资源中，否则统一投影会丢弃它们。
        var resource = descriptor.dataAccess().resources().getFirst();
        assertThat(descriptor.fields()).extracting(field -> field.key()).contains("agreementType");
        for (var operation : approvals) {
            for (var field : operation.interaction().capabilities().getFirst().fields()) {
                assertThat(resource.fields()).anySatisfy(declared -> {
                    assertThat(declared.field()).isEqualTo(field.key());
                    assertThat(declared.modes()).isNotEmpty();
                });
            }
        }
        assertThat(descriptor.dataAccess().operationScopes()).containsOnlyKeys(
                "list", "create", "update", "delete", "reference", "submit", "change", "discardChange",
                "submitChange", "terminate");
    }

    @Test
    void lifecycleAndApprovalStatementsBindTenantRecordAndFrozenConditions() {
        var configuration = new Configuration();
        configuration.setDefaultScriptingLanguage(ScopedQueryLanguageDriver.class);
        configuration.addMapper(AgreementLifecycleMapper.class);
        configuration.addMapper(AgreementApprovalMapper.class);
        var id = UUID.randomUUID().toString();
        var revision = UUID.randomUUID().toString();
        var actor = UUID.randomUUID().toString();
        var input = new java.util.LinkedHashMap<String, Object>();
        input.put("tenant", UUID.randomUUID().toString());
        input.put("id", id);
        input.put("revision", revision);
        input.put("source", revision);
        input.put("actor", actor);
        input.put("version", 3L);
        input.put("basisVersion", 3L);
        input.put("round", 1);
        input.put("purpose", "CREATE");
        input.put("instance", "instance-1");
        input.put("delivery", "delivery-1");
        input.put("result", "APPROVED");
        input.put("status", "EFFECTIVE");
        input.put("pendingAction", "NONE");
        input.put("currentRevision", revision);
        input.put("workingRevision", revision);
        input.put("revisionNo", 1);
        input.put("effective", 1);
        input.put("companyId", id);
        input.put("departmentId", id);
        input.put("staffId", id);
        input.put("terminationDate", LocalDate.of(2026, 12, 31));
        input.put("terminationReason", "原因");
        input.put("lock", true);
        input.put("access", new Predicate(" AND a.agreement_type = ?", List.of("PURCHASE")));
        var lifecycle = AgreementLifecycleMapper.class.getName() + ".";
        var approval = AgreementApprovalMapper.class.getName() + ".";
        for (var name : List.of("freeze", "submitRevision", "insertApproval", "bindHead", "bindApproval",
                "copyRevision", "copyLines", "copySettlements", "copyTerms", "startChange", "discardRevision",
                "discardChange", "lock", "lockRevision", "lines", "settlements")) {
            var sql = configuration.getMappedStatement(lifecycle + name).getBoundSql(input);
            assertThat(sql.getSql()).contains("tenant_id").doesNotContain("/*appnexus-bind:");
            assertThat(sql.getParameterMappings()).extracting(mapping -> mapping.getProperty()).contains("tenant");
        }
        var copy = configuration.getMappedStatement(lifecycle + "copyRevision").getBoundSql(input);
        assertThat(copy.getSql()).contains("'CHANGE', 'DRAFT'", "revision_status = 'EFFECTIVE'");
        assertThat(configuration.getMappedStatement(lifecycle + "copyLines").getBoundSql(input).getSql())
                .contains("line_key");
        var frozen = configuration.getMappedStatement(approval + "approval").getBoundSql(input);
        assertThat(frozen.getSql()).contains("FOR UPDATE", "approval_state IS NOT NULL")
                .doesNotContain("agr_agreement_line", "agr_agreement_term");
        var finish = configuration.getMappedStatement(approval + "finishHead").getBoundSql(input);
        assertThat(finish.getSql()).contains("version = ?", "approval_instance_id = ?",
                "approval_state = 'SUBMITTED'", "approval_delivery_id IS NULL", "updated_by = NULL");
        assertThat(finish.getParameterMappings()).extracting(mapping -> mapping.getProperty())
                .contains("tenant", "id", "actor", "version", "instance", "delivery", "result", "purpose");
        assertThat(configuration.getMappedStatement(approval + "finishApproval").getBoundSql(input).getSql())
                .contains("round_no = ?", "instance_id = ?", "result IS NULL");
    }

    /** 验证 SupplyAgreement 字段模型覆盖全部 11 个操作及 15 个路由（14 HTTP + 1 定时到期），并拦截越界/伪造入参字段。 */
    @Test
    void fieldModelCoversAllDeclaredOperationsAndRejectsForgedInputs() {
        var declaration = new SupplyAgreementDeclaration(() -> null);
        var model = declaration.fieldModel().orElseThrow();
        var descriptorOps = declaration.descriptor().operations().stream()
                .map(operation -> operation.operationCode()).toList();
        assertThat(model.operations().keySet()).containsExactlyInAnyOrderElementsOf(descriptorOps);
        assertThat(declaration.fieldRoutes().routes()).hasSize(15);
        var createRoute = declaration.fieldRoutes().routes()
                .get("com.appnexus.supplychain.agreement.adapter.web.agreement.SupplyAgreementController#create");
        assertThat(createRoute).isNotNull();
        assertThat(createRoute.accepts(Map.of("agreementNo", "A-1", "agreementType", "PURCHASE"))).isTrue();
        assertThat(createRoute.accepts(Map.of("agreementNo", "A-1", "tenantId", UUID.randomUUID().toString()))).isFalse();
        assertThat(createRoute.accepts(Map.of("agreementNo", "A-1", "purchaseAmount", 999))).isFalse();
        assertThat(createRoute.accepts(Map.of("agreementNo", "A-1", "status", "EFFECTIVE"))).isFalse();
    }
}
