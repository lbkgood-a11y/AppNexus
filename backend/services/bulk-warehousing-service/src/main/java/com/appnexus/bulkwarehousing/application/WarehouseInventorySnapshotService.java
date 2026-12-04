package com.appnexus.bulkwarehousing.application;

import com.appnexus.bulkwarehousing.api.WarehouseBalances;
import com.appnexus.bulkwarehousing.api.WarehouseInventorySnapshotUseCase;
import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.authorization.AccessAuthorization.Subject;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.error.AppException;
import java.util.Map;
import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.contracts.operation.ReferenceNames.Key;
import java.util.LinkedHashSet;
import java.util.ArrayList;
import com.appnexus.platform.tenant.ScheduledTenantReadScope;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.UUID;
import java.util.List;
import java.util.Objects;

/** 在同库事务采集授权库存，退出只读作用域后写入幂等快照。 */
public final class WarehouseInventorySnapshotService implements WarehouseInventorySnapshotUseCase {
    private final WarehouseBalances inventory;
    private final WarehouseInventorySnapshotRepository snapshots;
    private final ScheduledTenantReadScope reads;
    private final ScheduledOperations scheduled;
    private final ScopedWriteGate gate;
    private final AccessPlanning access;
    private final InventoryOverviewReferences references;

    /** @param inventory 原仓储授权读取用例 @param snapshots 快照事务端口
     * @param reads 已复核委托账号的只读范围 @param scheduled 系统操作统一准入 @param gate 同库事务许可
     * @param access 权威业务权限计划 @param references 原仓储引用授权端口 */
    public WarehouseInventorySnapshotService(WarehouseBalances inventory, WarehouseInventorySnapshotRepository snapshots,
            ScheduledTenantReadScope reads, ScheduledOperations scheduled, ScopedWriteGate gate, AccessPlanning access,
            InventoryOverviewReferences references) {
        this.inventory = inventory;
        this.snapshots = snapshots;
        this.reads = reads;
        this.scheduled = scheduled;
        this.gate = gate;
        this.access = access;
        this.references = references;
    }

    /** {@inheritDoc} */
    @Override public Result capture(Capture command) {
        return capture(command, null);
    }

    @Override public Result captureFor(VerifiedTenantContext context, Capture command) {
        Objects.requireNonNull(context);
        if (!context.tenantId().equals(command.tenantId()) || !context.accountId().equals(command.accountId())) {
            throw new SecurityException("Inventory snapshot subject mismatch");
        }
        return capture(command, context);
    }

    @Override public void validate(VerifiedTenantContext context, UUID warehouseId) {
        inventory.summarize(context, warehouseId);
    }

    /** {@inheritDoc} */
    @Override public Detail detail(VerifiedTenantContext context, UUID id, int offset) {
        if (id == null || offset < 0) throw new Rejection(400, "OUTBOUND_INPUT_INVALID");
        var subject = Subject.tenant(context.accountId(), context.tenantId(), context.memberId());
        return snapshots.transaction(() -> {
            var inventoryPlan = requireFullRead(subject, WarehouseBalances.OVERVIEW_PERMISSION, WarehouseBalances.RESOURCE);
            // 历史记录聚合后不保留每个货主的贡献，当前策略必须覆盖全部货主和商品。
            requireFullRead(subject, "masterdata.partner:read", "masterdata.partner");
            requireFullRead(subject, "masterdata.product:read", "masterdata.product");
            gate.authorizeOperation(inventoryPlan);
            var header = snapshots.header(context.tenantId(), id).orElseThrow(WarehouseInventorySnapshotService::missing);
            var warehouseKey = new Key(InventoryOverviewReferences.WAREHOUSE, header.warehouseId().toString());
            var warehouseName = ReferenceNames.resolveKeys(references, context, List.of(warehouseKey)).get(warehouseKey);
            if (warehouseName == null) throw missing();

            var records = snapshots.lines(context.tenantId(), id, offset);
            var keys = new LinkedHashSet<Key>();
            for (var row : records) {
                keys.add(new Key(InventoryOverviewReferences.PRODUCT, row.productId().toString()));
                keys.add(new Key(InventoryOverviewReferences.PRODUCT_UNIT, row.unitId().toString()));
            }
            var names = ReferenceNames.resolveKeys(references, context, keys);
            var result = new ArrayList<Line>();
            for (var row : records) {
                var product = names.get(new Key(InventoryOverviewReferences.PRODUCT, row.productId().toString()));
                var unit = names.get(new Key(InventoryOverviewReferences.PRODUCT_UNIT, row.unitId().toString()));
                if (product == null || unit == null) throw missing();
                if (result.size() < 50) {
                    result.add(new Line(row.productId(), product, row.unitId(), unit, row.onHand().toPlainString(), row.pending().toPlainString()));
                }
            }
            return new Detail(id, header.warehouseId(), warehouseName, header.businessDate(), header.observedAt(),
                List.copyOf(result), records.size() > 50);
        });
    }

    private AccessPlan requireFullRead(Subject subject, String permission, String resource) {
        var plan = access.plan(subject, permission, resource);
        if (!plan.tenantWide() || !plan.fields().isEmpty()) throw new Rejection(403, "OUTBOUND_ACCESS_DENIED");
        return plan;
    }

    private static AppException missing() {
        return AppException.of(new AppException.Definition("INVENTORY_SNAPSHOT_UNAVAILABLE",
            AppException.Kind.RESOURCE_UNAVAILABLE, Map.of()), Map.of());
    }

    private Result capture(Capture command, VerifiedTenantContext manual) {
        Objects.requireNonNull(command);
        Objects.requireNonNull(command.tenantId());
        Objects.requireNonNull(command.accountId());
        Objects.requireNonNull(command.warehouseId());
        var day = command.triggerAt().atZone(command.zone()).toLocalDate();
        return snapshots.transaction(() -> {
            // 包括重放，都先重新检查实际读取权限，不能凭业务键取得已有结果。
            var totals = manual == null ? reads.read(OPERATION, AUTHORITY, command.tenantId(), command.accountId(),
                context -> inventory.summarize(context, command.warehouseId()))
                : inventory.summarize(manual, command.warehouseId());
            gate.authorizeServiceOperation(command.tenantId(), AUTHORITY,
                List.of(command.warehouseId().toString(), day.toString()), () -> {
                    scheduled.require(OPERATION, AUTHORITY);
                    return true;
                });
            return snapshots.saveOnce(command.tenantId(), command.warehouseId(), day, totals);
        });
    }
}
