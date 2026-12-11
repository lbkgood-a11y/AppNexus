package com.appnexus.platform;

import com.appnexus.bulkwarehousing.api.WarehouseBalances;
import com.appnexus.bulkwarehousing.application.InventoryOverviewReferences;
import com.appnexus.bulkwarehousing.application.WarehouseBalanceService;
import com.appnexus.bulkwarehousing.application.WarehouseBalanceStore;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.platform.authorization.*;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 仓库授权和基础计量单位的聚合回归，使用受控读取夹具。 */
class WarehouseInventorySummaryTest {
    private final VerifiedTenantContext context = new VerifiedTenantContext(UUID.randomUUID(), UUID.randomUUID(),
        UUID.randomUUID(), 1);
    private final UUID warehouse = UUID.randomUUID();
    private final UUID product = UUID.randomUUID();
    private final UUID unit = UUID.randomUUID();
    private final UUID secondUnit = UUID.randomUUID();
    private final WarehouseBalanceStore store = mock(WarehouseBalanceStore.class);
    private final ScopedWriteGate gate = mock(ScopedWriteGate.class);
    private final AccessPlanning access = mock(AccessPlanning.class);

    /** 同一单位保留原精度，不同单位分别汇总。 */
    @Test
    void sumsOnlyMatchingProductAndUnit() {
        var service = service(null);
        when(store.overview(eq(context), any(), isNull(), eq(100))).thenReturn(List.of(
            row(unit, "0.000000000001", "0"), row(unit, "1.000000000002", "1"), row(secondUnit, "2", "0")));
        assertThat(service.summarize(context, warehouse)).containsExactlyInAnyOrder(
            new WarehouseBalances.InventoryTotal(product, unit, new BigDecimal("1.000000000003"), BigDecimal.ONE),
            new WarehouseBalances.InventoryTotal(product, secondUnit, new BigDecimal("2"), BigDecimal.ZERO));
        verify(gate).authorizeOperation(any());
    }

    /** 仓库不可见时不得开始读取库存。 */
    @Test
    void rejectsUnavailableWarehouseBeforeReadingStock() {
        var service = service(InventoryOverviewReferences.ACTIVE_WAREHOUSE);
        assertThatThrownBy(() -> service.summarize(context, warehouse)).isInstanceOf(Rejection.class);
        verify(store, never()).overview(any(), any(), any(), anyInt());
    }

    /** 部分货主不可见时不得将授权子集返回为整仓快照。 */
    @Test
    void rejectsPartiallyAuthorizedWarehouse() {
        var service = service(InventoryOverviewReferences.PARTNER);
        when(store.overview(eq(context), any(), isNull(), eq(100))).thenReturn(List.of(row(unit, "1", "0")));
        assertThatThrownBy(() -> service.summarize(context, warehouse)).isInstanceOf(Rejection.class);
    }

    private WarehouseBalanceService service(String hiddenType) {
        var subject = AccessAuthorization.Subject.tenant(context.accountId(), context.tenantId(), context.memberId());
        when(access.plan(subject, WarehouseBalances.OVERVIEW_PERMISSION, WarehouseBalances.RESOURCE))
            .thenReturn(new AccessPlan(subject, WarehouseBalances.OVERVIEW_PERMISSION, WarehouseBalances.RESOURCE,
                new DataScopeAuthorization.DataScope(DataScopeAuthorization.ScopeType.ALL, Set.of(), List.of()),
                Map.of(), Instant.now()));
        when(store.transaction(any())).thenAnswer(call -> call.<Supplier<?>>getArgument(0).get());
        return new WarehouseBalanceService(store, (context, keys) -> {
            var names = new HashMap<com.appnexus.contracts.operation.ReferenceNames.Key, String>();
            for (var key : keys) if (!key.type().equals(hiddenType)) names.put(key, "可见");
            return names;
        }, access, gate, mock(FieldProtection.class));
    }

    private WarehouseBalanceStore.OverviewSlice row(UUID baseUnit, String onHand, String pending) {
        return new WarehouseBalanceStore.OverviewSlice(UUID.randomUUID().toString(), "", warehouse.toString(),
            UUID.randomUUID().toString(), product.toString(), "PRODUCT", product.toString(), "",
            baseUnit.toString(), new BigDecimal(onHand), new BigDecimal(pending), null);
    }
}
