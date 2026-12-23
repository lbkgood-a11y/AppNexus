package com.appnexus.platform.businessobject.internal.application.configuration;

import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static org.assertj.core.api.Assertions.*;

import com.appnexus.contracts.businessobject.*;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * 验证业务对象三期抽象优化的核心契约约束：
 * 1. 封闭值域枚举的编译期与构造期校验；
 * 2. 可选能力 SPI（审批摘要、命令、创建、协作链接）解析与向后兼容桥接；
 * 3. 多态字段路由变体投影与未声明变体失败关闭；
 * 4. 协作输入日志脱敏及自动触发日期校验钩子。
 */
class BusinessObjectAbstractionTest {
  private static Descriptor minimalDescriptor(String type) {
    var op = new Operation("list", "查询", "List", "demo:read", type + ".list",
        new PageOperation("demo", "/demo", "演示", "Demo", "GET", "/api/demo"),
        List.of(),
        new InteractionContract(type + ".list", 1, type, "list", "查询", "List",
            InteractionContract.Trigger.USER_ACTION, List.of()));
    return new Descriptor(type, "演示", "Demo", "master-data", 1, Category.MASTER_DATA,
        List.of(), List.of(op),
        new DataAccess(AccessDomain.TENANT, List.of(
            new DataResource("demo.item", "", "演示", "Demo",
                List.of(new DataField("phone", "电话", "Phone", "PHONE", Set.of(FieldSecurityMode.MASKED, FieldSecurityMode.HIDDEN), true)))),
            Map.of("list", Set.of("ALL")),
            List.of(new DataDimension("code", "编码", "Code", "TEXT", Set.of("EQ", "IN")))));
  }

  @Test void enumsRejectInvalidValuesAndPreserveWireCodes() {
    assertThat(AccessDomain.fromCode("TENANT")).isEqualTo(AccessDomain.TENANT);
    assertThat(AccessDomain.fromCode("PLATFORM")).isEqualTo(AccessDomain.PLATFORM);
    assertThatThrownBy(() -> AccessDomain.fromCode("INVALID"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("BUSINESS_OBJECT_DATA_ACCESS_INVALID");

    assertThat(FieldSecurityMode.parse(Set.of("READ_ONLY", "MASKED", "HIDDEN")))
        .containsExactlyInAnyOrder(FieldSecurityMode.READ_ONLY, FieldSecurityMode.MASKED, FieldSecurityMode.HIDDEN);
    assertThatThrownBy(() -> new DataField("phone", "电话", "Phone", "PHONE", Set.of("UNKNOWN_MODE")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("BUSINESS_OBJECT_DATA_FIELD_MODE_INVALID");

    assertThatThrownBy(() -> new DataDimension("code", "编码", "Code", "TEXT", Set.of("LIKE")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("BUSINESS_OBJECT_DATA_DIMENSION_OPERATOR_INVALID");

    assertThat(TargetAction.isSupported("create")).isTrue();
    assertThat(TargetAction.isSupported("update")).isTrue();
    assertThat(TargetAction.isSupported("setStatus")).isTrue();
    assertThat(TargetAction.isSupported("delete")).isFalse();
    assertThat(ConditionOperator.find("GT")).get().extracting(ConditionOperator::numericOnly).isEqualTo(true);
    assertThat(ConditionOperator.find("EQ")).get().extracting(ConditionOperator::numericOnly).isEqualTo(false);
  }

  @Test void capabilitiesResolveDedicatedSpisAndLegacyBridges() {
    var desc = minimalDescriptor("SampleObject");
    var creationPort = new CreationPort() {
      @Override public CreationSchema schema() {
        return new CreationSchema(1, Map.of("code", "CODE"), Map.of("code", "CODE"), Set.of("code"), "", true);
      }
      @Override public String create(Context context, Map<String, String> values) { return "id-1"; }
    };
    var spiProvider = new ObjectCreationProvider() {
      @Override public Descriptor descriptor() { return desc; }
      @Override public CreationPort creationPort() { return creationPort; }
    };
    assertThat(BusinessObjectCapabilities.creationPort(spiProvider)).containsSame(creationPort);
    assertThat(BusinessObjectCapabilities.approvalSummary(spiProvider)).isEmpty();
    assertThat(BusinessObjectCapabilities.commands(spiProvider)).isEmpty();
    assertThat(BusinessObjectCapabilities.recordLink(spiProvider)).isEmpty();

    var legacyApproval = new Provider() {
      @Override public Descriptor descriptor() { return desc; }
      @Override public String approvalDocumentOperation() { return "SampleObject.list"; }
      @Override public Set<String> approvalSummaryFields() { return Set.of("code"); }
      @Override public Map<String, String> readApprovalSummary(Context c, String id, long v, Set<String> fields) {
        return Map.of("code", "S-001");
      }
    };
    var resolved = BusinessObjectCapabilities.approvalSummary(legacyApproval);
    assertThat(resolved).isPresent();
    assertThat(resolved.get().approvalDocumentOperation()).isEqualTo("SampleObject.list");
    assertThat(resolved.get().readApprovalSummary(new Context("t", "a", "r"), "id", 1L, Set.of("code")))
        .containsEntry("code", "S-001");
  }

  @Test void polymorphicFieldRouteProjectsDeclaredVariantAndRejectsUnknownVariant() {
    var defaultOutput = new ObjectFieldModel.Access(Set.of("total", "rows.code", "rows.name"), Set.of());
    var treeVariant = new ObjectFieldModel.Access(Set.of("parentCode", "total", "rows.code", "rows.leaf"), Set.of());
    var route = new ObjectFieldRoutes.Route("list", new ObjectFieldModel.Access(Set.of(), Set.of()),
        defaultOutput, Map.of("TREE", treeVariant));

    var defaultPayload = Map.of("total", 1, "secret", "x",
        "rows", List.of(Map.of("code", "CN", "name", "中国", "internal", "drop")));
    @SuppressWarnings("unchecked")
    var projectedDefault = (Map<String, Object>) route.projectVariant(null, defaultPayload);
    assertThat(projectedDefault).containsOnlyKeys("total", "rows");
    assertThat((List<Map<String, Object>>) projectedDefault.get("rows"))
        .containsExactly(Map.of("code", "CN", "name", "中国"));

    var treePayload = Map.of("parentCode", "", "total", 1,
        "rows", List.of(Map.of("code", "CN", "leaf", false, "name", "drop-in-tree-variant")));
    @SuppressWarnings("unchecked")
    var projectedTree = (Map<String, Object>) route.projectVariant("TREE", treePayload);
    assertThat(projectedTree).containsOnlyKeys("parentCode", "total", "rows");
    assertThat((List<Map<String, Object>>) projectedTree.get("rows"))
        .containsExactly(Map.of("code", "CN", "leaf", false));

    assertThatThrownBy(() -> route.projectVariant("UNKNOWN", treePayload))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("未声明端点返回变体");
  }

  @Test void linkInputRedactsLogsAndRecordLinkValidatesAutoTriggerDateHook() {
    var input = new LinkInput(UUID.randomUUID(), UUID.randomUUID(), "SENSITIVE_ID", "RAW-999");
    assertThat(input.toString()).isEqualTo("LinkInput[redacted]");

    RecordLink link = new RecordLink() {
      @Override public boolean accepts(LinkInput in, boolean automatic) { return true; }
      @Override public String target() { return "Target.create"; }
      @Override public Map<String, Object> options(Context c, UUID record) { return Map.of(); }
      @Override public UUID execute(Context c, UUID record, LinkInput in, java.util.function.Consumer<UUID> onCreated) {
        return UUID.randomUUID();
      }
    };
    String today = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString();
    String tomorrow = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString();
    assertThatCode(() -> link.validateAutoTriggerValue("DATE", today)).doesNotThrowAnyException();
    assertThatThrownBy(() -> link.validateAutoTriggerValue("DATE", tomorrow))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_INPUT_INVALID");
    assertThatThrownBy(() -> link.validateAutoTriggerValue("TEXT", today))
        .isInstanceOf(Rejection.class)
        .hasMessage("BUSINESS_OBJECT_INPUT_INVALID");
  }
}
