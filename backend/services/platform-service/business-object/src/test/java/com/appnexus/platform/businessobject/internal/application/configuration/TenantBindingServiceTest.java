package com.appnexus.platform.businessobject.internal.application.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.appnexus.contracts.businessobject.BusinessObjects.ApprovalContract;
import com.appnexus.contracts.businessobject.BusinessObjects.Context;
import com.appnexus.contracts.businessobject.BusinessObjects.Descriptor;
import com.appnexus.contracts.businessobject.BusinessObjects.Field;
import com.appnexus.contracts.businessobject.BusinessObjects.Operation;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.businessobject.port.ConfigurationCodec;
import com.appnexus.platform.businessobject.port.ConfigurationStore;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 回归绑定事实与工作流快照各自使用的字段契约。 */
class TenantBindingServiceTest {
  @Test
  void verifiesDeclaredFactsInTheWorkflowSnapshot() {
    var context = new Context("test-tenant", "test-actor", "test-request");
    var resolutionId = "test-resolution";
    var type = "TestAgreement";
    var objectId = "test-agreement";
    var entry = "agreementApproval";
    var catalog = mock(DeclaredObjectCatalog.class);
    var store = mock(ConfigurationStore.class);
    var codec = mock(ConfigurationCodec.class);
    var descriptor = mock(Descriptor.class);
    var operation = mock(Operation.class);
    var service = new TenantBindingService(catalog, null, store, store, null, codec, null, null);

    when(catalog.descriptor(type)).thenReturn(descriptor);
    when(descriptor.fields()).thenReturn(List.of(new Field("type", "类型", "Type", "TEXT", "", true)));
    when(catalog.action(type, "submit")).thenReturn(operation);
    when(catalog.approval(descriptor, operation)).thenReturn(new ApprovalContract("create", entry, Set.of("APPROVED")));
    when(store.resolutionById(context.tenantId(), context.actorId(), resolutionId)).thenReturn(List.of(Map.of(
        "id", resolutionId, "object_type", type, "object_id", objectId, "basis_version", 2L,
        "configuration_version", 1, "definition_id", "definition", "definition_version", 1,
        "facts", "stored-facts", "operation_code", "submit", "service", "WORKFLOW")));
    when(codec.facts("stored-facts")).thenReturn(Map.of("type", "PURCHASE"));

    var resolution = service.verifyApproval(context, resolutionId, type, objectId, 2L,
        Map.of("type", "PURCHASE", "number", "TEST-1"), "create", entry);
    assertThat(resolution.facts()).containsExactlyEntriesOf(Map.of("type", "PURCHASE"));

    // 绑定事实缺失或改值同样拒绝，额外任务字段不会掩盖差异。
    for (var snapshot : List.of(Map.of("number", "TEST-1"), Map.of("type", "SALES", "number", "TEST-1"))) {
      assertThatThrownBy(() -> service.verifyApproval(context, resolutionId, type, objectId, 2L,
          snapshot, "create", entry)).isInstanceOf(Rejection.class).hasMessage("BUSINESS_OBJECT_IDEMPOTENCY_CONFLICT");
    }
  }
}
