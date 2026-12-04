package com.appnexus.bulkwarehousing.application;

import com.appnexus.bulkwarehousing.api.WarehouseBalances.InventoryTotal;
import com.appnexus.bulkwarehousing.api.WarehouseInventorySnapshotUseCase.Result;
import java.time.LocalDate;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** 仓储快照事务端口，只有本模块持久化适配器可以实现。 */
public interface WarehouseInventorySnapshotRepository {
    /** 已按可信租户和快照 ID 定位的快照头。 */
    record Header(UUID id, UUID warehouseId, LocalDate businessDate, Instant observedAt) {}

    /** @return 当前租户的快照头 */
    Optional<Header> header(UUID tenant, UUID snapshot);

    /** @return 当前租户的明细页，包含用于判断下一页的一条附加记录 */
    List<InventoryTotal> lines(UUID tenant, UUID snapshot, int offset);

    /** @return 同库事务结果，任何明细失败时主记录一同回滚 */
    <T> T transaction(Supplier<T> work);

    /**
     * @param tenant 真实执行租户
     * @param warehouse 经仓储读取校验的仓库
     * @param day 原计划时区的营业日期
     * @param totals 同一事务内授权采集的聚合结果
     * @return 首次存储或已有业务键对应的快照引用
     */
    Result saveOnce(UUID tenant, UUID warehouse, LocalDate day, List<InventoryTotal> totals);
}
