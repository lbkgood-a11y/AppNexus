package com.appnexus.bulkwarehousing.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.List;
import com.appnexus.platform.tenant.VerifiedTenantContext;

/** 仓储日快照固定调度用例，由组合应用传入已领取执行的可信计划事实。 */
public interface WarehouseInventorySnapshotUseCase {
    /** 已声明的进程内捕获操作。 */
    String OPERATION = "BulkWarehouseStockBalance.capture_daily_snapshot";
    /** 调度读取与同事务快照写入的固定系统许可。 */
    String AUTHORITY = "system.warehousing.inventorysnapshot:capture";

    /**
     * 快照采集命令，仅从服务端可信执行记录构造。
     * @param tenantId 计划所在租户
     * @param accountId 已记录的业务授权委托账号，执行审计不伪造成该账号
     * @param warehouseId 计划绑定仓库
     * @param triggerAt 计划的触发时刻，补跑仍使用原时刻
     * @param zone 计划 IANA 时区，用于计算业务日期
     */
    record Capture(UUID tenantId, UUID accountId, UUID warehouseId, Instant triggerAt, ZoneId zone) {}

    /** 幂等快照引用及实际采集时间，读取快照内容需要原业务授权。 */
    record Result(UUID id, LocalDate businessDate, Instant observedAt) {}

    /** @return 本次采集结果或同仓同日已有结果，权限拒绝时不返回历史引用 */
    Result capture(Capture command);

    /** @return 本次交互执行结果，使用当前认证租户主体 */
    Result captureFor(com.appnexus.platform.tenant.VerifiedTenantContext context, Capture command);

    /** 按原引用权限投影的按商品和基础单位汇总行。 */
    record Line(UUID productId, String productName, UUID unitId, String unitName, String onHand, String pending) {}

    /** 快照头及本次授权明细页。 */
    record Detail(UUID id, UUID warehouseId, String warehouseName, LocalDate businessDate, Instant observedAt,
                  List<Line> lines, boolean hasMore) {}

    /**
     * 通过快照 UUID 读取授权内容。
     * @param context 服务端可信租户成员
     * @param id 快照 UUID
     * @param offset 偏移条数，最小值 0，每页最多 50 条
     * @return 授权仓库及快照明细
     */
    Detail detail(VerifiedTenantContext context, UUID id, int offset);

    /** 配置计划时复用实际仓库和库存读取授权。 */
    void validate(com.appnexus.platform.tenant.VerifiedTenantContext context, UUID warehouseId);
}
