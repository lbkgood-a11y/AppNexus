package com.appnexus.bulkwarehousing.adapter.persistence;

import com.appnexus.bulkwarehousing.api.WarehouseBalances.InventoryTotal;
import com.appnexus.bulkwarehousing.api.WarehouseInventorySnapshotUseCase.Result;
import com.appnexus.bulkwarehousing.application.WarehouseInventorySnapshotRepository;
import java.util.Optional;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 通过数据库业务唯一键串行化采集写入，不覆盖首份快照。 */
public final class MyBatisWarehouseInventorySnapshotRepository implements WarehouseInventorySnapshotRepository {
    private final WarehouseInventorySnapshotMapper mapper;
    private final TransactionTemplate transaction;

    /** @param mapper 已绑定同库许可的固定 SQL @param manager 余额与快照共用的数据源事务管理器 */
    public MyBatisWarehouseInventorySnapshotRepository(WarehouseInventorySnapshotMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.transaction = new TransactionTemplate(manager);
    }

    @Override public <T> T transaction(Supplier<T> work) {
        return transaction.execute(status -> work.get());
    }

    @Override public Optional<Header> header(UUID tenant, UUID snapshot) {
        return Optional.ofNullable(mapper.header(tenant.toString(), snapshot.toString())).map(row ->
            new Header(UUID.fromString(row.id()), UUID.fromString(row.warehouseId()), row.businessDate(), row.observedAt()));
    }

    @Override public List<InventoryTotal> lines(UUID tenant, UUID snapshot, int offset) {
        return mapper.lines(tenant.toString(), snapshot.toString(), offset).stream().map(row ->
            new InventoryTotal(UUID.fromString(row.productId()), UUID.fromString(row.unitId()), row.onHand(), row.pending())).toList();
    }

    @Override public Result saveOnce(UUID tenant, UUID warehouse, LocalDate day, List<InventoryTotal> totals) {
        var proposed = UUID.randomUUID().toString();
        var tenantId = tenant.toString();
        var warehouseId = warehouse.toString();
        var businessDate = day.toString();
        mapper.insert(tenantId, warehouseId, businessDate, proposed);
        var saved = mapper.find(tenantId, warehouseId, businessDate);
        if (saved == null) throw new IllegalStateException("Inventory snapshot unavailable");
        if (proposed.equals(saved.id())) {
            for (var total : totals) {
                if (mapper.insertLine(tenantId, warehouseId, businessDate, proposed, UUID.randomUUID().toString(),
                        total.productId().toString(), total.unitId().toString(), total.onHand(), total.pending()) != 1) {
                    throw new IllegalStateException("Inventory snapshot line was not persisted");
                }
            }
        }
        return new Result(UUID.fromString(saved.id()), day, saved.observedAt());
    }
}
