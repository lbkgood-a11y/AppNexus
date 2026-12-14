package com.appnexus.platform.businessobject.internal.application.configuration;

import com.appnexus.contracts.businessobject.*;
import com.appnexus.platform.businessobject.BusinessObjectUseCases;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules;
import com.appnexus.platform.businessobject.internal.domain.configuration.ObjectGovernanceRules.GovernanceTier;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 验证业务对象三层治理边界、租户授权准入及历史误授权屏蔽行为。 */
class ObjectGovernanceTierTest {
  private static final String TENANT_ID = "11111111-1111-1111-1111-111111111111";
  private final ConfigurationStore store = mock(ConfigurationStore.class);
  private final ConfigurationCodec codec = mock(ConfigurationCodec.class);
  private final BusinessObjectPlatform platform = mock(BusinessObjectPlatform.class);
  private final ConfigurationTransaction tx = new ConfigurationTransaction() {
    @Override public void run(Runnable action) { action.run(); }
    @Override public <T> T call(java.util.function.Supplier<T> action) { return action.get(); }
  };
  private final Context platformCtx = new Context(null, "platform-admin", "req-1");
  private final Context tenantCtx = new Context(TENANT_ID, "tenant-admin", "req-2");
  private final PageOperation page = new PageOperation("demo", "/demo", "演示", "Demo", "GET", "/api/demo");

  ObjectGovernanceTierTest() {
    when(platform.platformAdministrator("platform-admin")).thenReturn(true);
    when(platform.tenantAdministrator(tenantCtx)).thenReturn(true);
    when(platform.tenantExists(TENANT_ID)).thenReturn(true);
    when(store.typeState(any())).thenReturn(List.of(Map.of("enabled", true, "revision", 1L)));
  }

  private Provider systemAccountProvider() {
    var op = new Operation("list", "查询", "List", "account:read", "Account.list", page, List.of(),
        new InteractionContract("Account.list", 1, "Account", "list", "查询", "List",
            InteractionContract.Trigger.USER_ACTION, List.of()));
    var access = new DataAccess("PLATFORM", List.of(new DataResource("platform.account", "", "账号", "Account", List.of())), Map.of());
    var desc = new Descriptor("Account", "账号", "Account", "identity", 2, Category.SYSTEM, List.of(), List.of(op), access);
    return () -> desc;
  }

  private Provider workflowEngineProvider() {
    var op = new Operation("list", "查询", "List", "workflow:read", "WorkflowJob.list", page, List.of(),
        new InteractionContract("WorkflowJob.list", 1, "WorkflowJob", "list", "查询", "List",
            InteractionContract.Trigger.USER_ACTION, List.of()));
    var access = new DataAccess("TENANT", List.of(new DataResource("workflow.job", "", "流程作业", "Workflow Job", List.of())), Map.of());
    var desc = new Descriptor("WorkflowJob", "流程作业", "Workflow Job", "workflow", 2, Category.LEDGER, List.of(), List.of(op), access);
    return () -> desc;
  }

  private Provider basicBusinessProvider() {
    var op = new Operation("list", "查询", "List", "org.type:read", "OrgType.list", page, List.of(),
        new InteractionContract("OrgType.list", 1, "OrgType", "list", "查询", "List",
            InteractionContract.Trigger.USER_ACTION, List.of()));
    var access = new DataAccess("TENANT", List.of(new DataResource("org.type", "", "组织类型", "Org Type", List.of())), Map.of());
    var desc = new Descriptor("OrgType", "组织类型", "Org Type", "organization", 1, Category.MASTER_DATA, List.of(), List.of(op), access);
    return () -> desc;
  }

  private Provider configurableCodingProvider() {
    var op = new Operation("create", "新增", "Create", "partner:create", "Partner.create", page, List.of(),
        new InteractionContract("Partner.create", 1, "Partner", "create", "新增", "Create",
            InteractionContract.Trigger.USER_ACTION, List.of()));
    var access = new DataAccess("TENANT", List.of(new DataResource("md.partner", "", "客商", "Partner", List.of())), Map.of());
    var desc = new Descriptor("Partner", "客商", "Partner", "master-data", 1, Category.MASTER_DATA,
        List.of(), List.of(op), access, List.of(new CodingField("code", "create", 64)));
    return () -> desc;
  }

  private Provider configurableCreationProvider() {
    var op = new Operation("create", "新增", "Create", "warehouse:create", "Warehouse.create", page, List.of(),
        new InteractionContract("Warehouse.create", 1, "Warehouse", "create", "新增", "Create",
            InteractionContract.Trigger.USER_ACTION, List.of()));
    var access = new DataAccess("TENANT", List.of(new DataResource("md.warehouse", "", "仓库", "Warehouse", List.of())), Map.of());
    var desc = new Descriptor("Warehouse", "仓库", "Warehouse", "master-data", 1, Category.MASTER_DATA, List.of(), List.of(op), access);
    var creation = mock(CreationPort.class);
    when(creation.schema()).thenReturn(new CreationSchema(1, Map.of("code", "TEXT"), Map.of("code", "TEXT"), Set.of("code"), "", true));
    return new Provider() {
      @Override public Descriptor descriptor() { return desc; }
      @Override public CreationPort creationPort() { return creation; }
    };
  }

  @Test void derivesThreeGovernanceTiersWithoutHardcodedNames() {
    assertThat(ObjectGovernanceRules.tier(systemAccountProvider())).isEqualTo(GovernanceTier.SYSTEM_RESOURCE);
    assertThat(ObjectGovernanceRules.tier(workflowEngineProvider())).isEqualTo(GovernanceTier.SYSTEM_RESOURCE);
    assertThat(ObjectGovernanceRules.tier(basicBusinessProvider())).isEqualTo(GovernanceTier.BASIC_BUSINESS_OBJECT);
    assertThat(ObjectGovernanceRules.tier(configurableCodingProvider())).isEqualTo(GovernanceTier.CONFIGURABLE_BUSINESS_OBJECT);
    assertThat(ObjectGovernanceRules.tier(configurableCreationProvider())).isEqualTo(GovernanceTier.CONFIGURABLE_BUSINESS_OBJECT);
    assertThat(ObjectGovernanceRules.configurableCapabilities(basicBusinessProvider())).isEmpty();
    assertThat(ObjectGovernanceRules.configurableCapabilities(configurableCodingProvider())).containsExactly("CODING");
    assertThat(ObjectGovernanceRules.configurableCapabilities(configurableCreationProvider())).containsExactly("CREATION");
  }

  @Test void platformCatalogExposesAllTiersWhileTenantCatalogOnlyShowsConfigurableGrantedObjects() {
    var service = BusinessObjectUseCases.configuration(store, tx, codec, platform, () -> null,
        List.of(systemAccountProvider(), workflowEngineProvider(), basicBusinessProvider(),
            configurableCodingProvider(), configurableCreationProvider()), () -> null);
    // 模拟数据库存在历史误授权记录（含 L1 和 L2），同时覆盖平台治理摘要与租户配置摘要边界隔离
    when(store.tenantGranted(eq(TENANT_ID), any())).thenReturn(true);
    when(store.activeGrantCounts("platform-admin")).thenReturn(Map.of("Partner", 3, "Account", 1));
    when(store.allDisabledOperations("platform-admin")).thenReturn(Map.of("Partner", "[\"Partner.create\"]"));
    when(codec.operations("[\"Partner.create\"]")).thenReturn(List.of("Partner.create"));
    var draftBinding = new Binding("b1", "默认", null, 0, List.of(), "create", "BUSINESS", "Partner.create", null);
    when(store.tenantConfigurations(TENANT_ID)).thenReturn(List.of(
        Map.of("objectType", "Partner", "revision", 1L, "publishedVersion", 0, "draft", "draftJson")));
    when(codec.bindings("draftJson")).thenReturn(List.of(draftBinding));
    when(store.tenantEncoderSummaries(TENANT_ID)).thenReturn(Map.of("Partner", Map.of("total", 2, "enabled", 1)));
    when(store.tenantLatestCreations(TENANT_ID)).thenReturn(List.of(
        Map.of("objectType", "Warehouse", "enabled", true, "targetType", "StorageArea")));

    var platformRows = service.catalog(platformCtx, true);
    assertThat(platformRows).hasSize(5);
    assertThat(platformRows).anySatisfy(row -> {
      assertThat(((Descriptor) row.get("descriptor")).objectType()).isEqualTo("Account");
      assertThat(row.get("governanceTier")).isEqualTo("SYSTEM_RESOURCE");
      assertThat(row.get("tenantConfigurable")).isEqualTo(false);
      assertThat(row.get("configurationSummary")).isNull();
      assertThat(row.get("governanceSummary")).isEqualTo(Map.of("grantCount", 1, "totalEntryCount", 1, "disabledEntryCount", 0));
    });
    assertThat(platformRows).anySatisfy(row -> {
      assertThat(((Descriptor) row.get("descriptor")).objectType()).isEqualTo("Partner");
      assertThat(row.get("governanceTier")).isEqualTo("CONFIGURABLE_BUSINESS_OBJECT");
      assertThat(row.get("tenantConfigurable")).isEqualTo(true);
      assertThat(row.get("capabilities")).isEqualTo(List.of("CODING"));
      assertThat(row.get("governanceSummary")).isEqualTo(Map.of("grantCount", 3, "totalEntryCount", 1, "disabledEntryCount", 1));
      assertThat(row.get("configurationSummary")).isNull();
    });

    // 租户目录必须屏蔽 L1/L2，即使数据库保留历史授权行，且绝不返回平台治理摘要或内部字段模型
    var tenantRows = service.catalog(tenantCtx, false);
    assertThat(tenantRows).extracting(row -> ((Descriptor) row.get("descriptor")).objectType())
        .containsExactly("Partner", "Warehouse");
    assertThat(tenantRows).anySatisfy(row -> {
      assertThat(((Descriptor) row.get("descriptor")).objectType()).isEqualTo("Partner");
      assertThat(row.get("governanceSummary")).isNull();
      assertThat(row.get("fieldModel")).isNull();
      @SuppressWarnings("unchecked")
      var summary = (Map<String, Object>) row.get("configurationSummary");
      assertThat(summary.get("status")).isEqualTo("DRAFT_PENDING");
      assertThat(summary.get("hasDraftChanges")).isEqualTo(true);
      assertThat(summary.get("draftBindingCount")).isEqualTo(1);
      assertThat(summary.get("encoderCount")).isEqualTo(2);
      assertThat(summary.get("enabledEncoderCount")).isEqualTo(1);
    });
    assertThat(tenantRows).anySatisfy(row -> {
      assertThat(((Descriptor) row.get("descriptor")).objectType()).isEqualTo("Warehouse");
      @SuppressWarnings("unchecked")
      var summary = (Map<String, Object>) row.get("configurationSummary");
      assertThat(summary.get("status")).isEqualTo("CONFIGURED");
      assertThat(summary.get("creationEnabled")).isEqualTo(true);
    });
  }

  @Test void grantBlocksNewEnablementForNonConfigurableObjectsButAllowsRevokingLegacyGrants() {
    var service = BusinessObjectUseCases.configuration(store, tx, codec, platform, () -> null,
        List.of(systemAccountProvider(), basicBusinessProvider(), configurableCodingProvider()), () -> null);

    assertThatThrownBy(() -> service.grant(platformCtx, "Account", TENANT_ID, true))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
    assertThatThrownBy(() -> service.grant(platformCtx, "OrgType", TENANT_ID, true))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");

    // 历史遗留授权允许平台管理员显式收回
    service.grant(platformCtx, "Account", TENANT_ID, false);
    verify(store).saveTenantGrant(TENANT_ID, "Account", false);

    // L3 可配置业务对象允许正常授权
    service.grant(platformCtx, "Partner", TENANT_ID, true);
    verify(store).saveTenantGrant(TENANT_ID, "Partner", true);
  }

  @Test void tenantManagementRejectsSystemResourcesAndBlocksWritesOnBasicObjects() {
    var service = BusinessObjectUseCases.configuration(store, tx, codec, platform, () -> null,
        List.of(systemAccountProvider(), basicBusinessProvider(), configurableCodingProvider()), () -> null);
    when(store.tenantGranted(eq(TENANT_ID), any())).thenReturn(true);

    // L1 即使存在历史授权行，租户侧读取配置和就绪检查一律拒绝
    assertThatThrownBy(() -> service.configuration(tenantCtx, "Account"))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_CONFIGURATION_DENIED");
    assertThatThrownBy(() -> service.readiness(tenantCtx, "Account"))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_CONFIGURATION_DENIED");

    // 有效历史行不授予 L2 读取草稿、诊断或工作台的资格。
    assertThatThrownBy(() -> service.configuration(tenantCtx, "OrgType"))
        .isInstanceOf(Rejection.class).hasMessage("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
    assertThatThrownBy(() -> service.readiness(tenantCtx, "OrgType"))
        .isInstanceOf(Rejection.class).hasMessage("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
    assertThatThrownBy(() -> service.studio(tenantCtx, "OrgType"))
        .isInstanceOf(Rejection.class).hasMessage("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
    // L2 不允许写入保存或发布
    assertThatThrownBy(() -> service.save(tenantCtx, "OrgType", -1, List.of()))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
    assertThatThrownBy(() -> service.publish(tenantCtx, "OrgType", 0))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_NOT_TENANT_CONFIGURABLE");
  }

  /** 打印场景可选并不代表渲染服务可用。失败不追加快照，恢复后可用同一修订号重试。 */
  @Test void printPublicationRequiresOnlineRenderer() {
    var print = new InteractionContract.Capability(InteractionContract.Service.PRINT,
        InteractionContract.Completion.CONFIRMATION, "print", "", List.of(), Set.of(), "Print", 1);
    var op = new Operation("print", "打印", "Print", "order:print", "Order.print", page, List.of(),
        new InteractionContract("Order.print", 1, "Order", "print", "打印", "Print",
            InteractionContract.Trigger.USER_ACTION, List.of(print)));
    Provider provider = () -> new Descriptor("Order", "订单", "Order", "sales", 1,
        Category.TRANSACTION, List.of(), List.of(op));
    var port = mock(com.appnexus.contracts.printing.BusinessPrinting.class);
    when(port.scenes(any(), eq("Print"))).thenReturn(List.of(
        new com.appnexus.contracts.printing.BusinessPrinting.Scene("scene", "order", "订单", "Print")));
    var service = BusinessObjectUseCases.configuration(store, tx, codec, platform, () -> null,
        List.of(provider), () -> port);
    when(store.tenantGranted(TENANT_ID, "Order")).thenReturn(true);
    when(store.typeEnabled("Order")).thenReturn(true);
    when(store.lockConfiguration(TENANT_ID, "Order")).thenReturn(
        List.of(Map.of("revision", 0L, "published_version", 0, "draft", "draft")));
    when(codec.bindings("draft")).thenReturn(List.of(new Binding(UUID.randomUUID().toString(), "打印",
        null, 0, List.of(), "print", "PRINT", "Order.print", "order")));
    when(codec.encode(any())).thenReturn("encoded");
    assertThatThrownBy(() -> service.publish(tenantCtx, "Order", 0))
        .isInstanceOf(Rejection.class).hasMessage("PRINT_UNAVAILABLE");
    verify(store, never()).appendConfigurationVersion(any(), any(), anyInt(), anyInt(), any(), any());
    when(port.rendererOnline(any())).thenReturn(true);
    service.publish(tenantCtx, "Order", 0);
    verify(store).appendConfigurationVersion(TENANT_ID, "Order", 1, 1, "encoded", tenantCtx.actorId());
  }

  @Test void configurationReturnsPublishedHistoryWithCompatibilityFlags() {
    var wf = new InteractionContract.Capability(InteractionContract.Service.WORKFLOW,
        InteractionContract.Completion.CALLBACK, "approve", "approval", List.of(), Set.of("APPROVED"), "Order", 1);
    var op = new Operation("issue", "签发", "Issue", "order:issue", "Order.issue", page, List.of(),
        new InteractionContract("Order.issue", 1, "Order", "issue", "签发", "Issue",
            InteractionContract.Trigger.USER_ACTION, List.of(wf)));
    var access = new DataAccess("TENANT", List.of(new DataResource("biz.order", "", "订单", "Order", List.of())), Map.of());
    var desc = new Descriptor("Order", "订单", "Order", "bulk-warehousing", 2, Category.TRANSACTION, List.of(), List.of(op), access);
    Provider orderProvider = () -> desc;
    var service = BusinessObjectUseCases.configuration(store, tx, codec, platform, () -> null,
        List.of(orderProvider), () -> null);
    when(store.tenantGranted(TENANT_ID, "Order")).thenReturn(true);
    var binding = new Binding("b1", "默认审批", "wf-1", 1, List.of(), "issue", "WORKFLOW", "Order.issue", null);
    when(store.configuration(TENANT_ID, "Order")).thenReturn(List.of(Map.of("revision", 2L, "published_version", 2, "draft", "draftJson")));
    when(store.publishedConfigurationState(TENANT_ID, "Order")).thenReturn(List.of(Map.of("published_version", 2, "published", "pubJson")));
    when(store.configurationVersions(TENANT_ID, "Order")).thenReturn(List.of(
        Map.of("version", 2, "descriptorVersion", 2, "bindings", "pubJson", "createdAt", "2026-12-10T10:00:00Z"),
        Map.of("version", 1, "descriptorVersion", 1, "bindings", "oldJson", "createdAt", "2026-12-01T10:00:00Z")));
    when(codec.bindings("draftJson")).thenReturn(List.of(binding));
    when(codec.bindings("pubJson")).thenReturn(List.of(binding));

    var config = service.configuration(tenantCtx, "Order");
    @SuppressWarnings("unchecked")
    var history = (List<Map<String, Object>>) config.get("publishedHistory");
    assertThat(history).hasSize(2);
    assertThat(history.get(0).get("version")).isEqualTo(2);
    assertThat(history.get(0).get("compatible")).isEqualTo(true);
    assertThat(history.get(1).get("version")).isEqualTo(1);
    assertThat(history.get(1).get("compatible")).isEqualTo(false);
  }

  @Test void supplementalRecordAccessDoesNotRequireConfigurationManagementRole() {
    var op = new Operation("update", "编辑", "Update", "notice:update", "Notice.update", page, List.of(),
        new InteractionContract("Notice.update", 1, "Notice", "update", "编辑", "Update",
            InteractionContract.Trigger.USER_ACTION, List.of()));
    var access = new DataAccess("TENANT", List.of(new DataResource("biz.notice", "", "通知", "Notice", List.of())), Map.of());
    var desc = new Descriptor("Notice", "通知", "Notice", "bulk-warehousing", 1, Category.TRANSACTION, List.of(), List.of(op), access);
    var link = mock(RecordLink.class);
    when(link.target()).thenReturn("Task.create");
    when(link.prerequisiteOutcomes()).thenReturn(Map.of());
    Provider noticeProvider = new Provider() {
      @Override public Descriptor descriptor() { return desc; }
      @Override public RecordLink recordLink() { return link; }
    };
    var operatorCtx = new Context(TENANT_ID, "operator-1", "req-op");
    when(platform.active(operatorCtx)).thenReturn(true);
    when(platform.tenantAdministrator(operatorCtx)).thenReturn(false);
    when(platform.extensionProtection(operatorCtx, "Notice")).thenReturn(new BusinessObjectPlatform.ExtensionProtection() {
      @Override public Map<String, String> modes() { return Map.of(); }
      @Override public String display(String key, String value) { return value; }
    });
    when(store.tenantGranted(TENANT_ID, "Notice")).thenReturn(true);
    when(store.typeEnabled("Notice")).thenReturn(true);
    when(store.studioFields(TENANT_ID, "Notice")).thenReturn(List.of(
        Map.of("fieldKey", "ext_note", "fieldType", "TEXT", "label", "备注", "revision", 0L)));
    when(store.extensionValues(eq(TENANT_ID), eq("Notice"), any())).thenReturn(List.of());

    var service = BusinessObjectUseCases.configuration(store, tx, codec, platform, () -> null,
        List.of(noticeProvider), () -> null);
    var recordId = UUID.randomUUID();
    var result = service.recordOptions(operatorCtx, "Notice", recordId, true);
    assertThat(result).containsKeys("definitions", "values", "restrictions", "autoField");
    verify(link).authorizeSupplementalRecord(operatorCtx, recordId, false);
    // 非配置管理员仍禁止读取配置管理视角 studio
    assertThatThrownBy(() -> service.studio(operatorCtx, "Notice"))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_CONFIGURATION_DENIED");
  }
}
