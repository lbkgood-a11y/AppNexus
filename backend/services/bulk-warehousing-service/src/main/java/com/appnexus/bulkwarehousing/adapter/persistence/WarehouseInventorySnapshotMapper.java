package com.appnexus.bulkwarehousing.adapter.persistence;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 固定的仓储快照语句，全部核对同事务的租户、仓库和营业日期绑定。 */
@Mapper
@PlatformScoped(tables={"bw_inventory_daily_snapshot","bw_inventory_daily_snapshot_line"})
public interface WarehouseInventorySnapshotMapper {
    /** 数据库返回的快照主键及观测时间。 */
    record SnapshotRow(String id, Instant observedAt) {}

    /** 快照详情的固定标识和日期投影。 */
    record HeaderRow(String id, String warehouseId, LocalDate businessDate, Instant observedAt) {}

    /** 详情只投影商品、计量单位和数量。 */
    record LineRow(String productId, String unitId, BigDecimal onHand, BigDecimal pending) {}

    @GuardedScope(tenant="tenant",operationPermissions="warehousing.coil.stockbalance:read_overview")
    @Select("""
        SELECT BIN_TO_UUID(id) id,BIN_TO_UUID(warehouse_id) warehouseId,business_date businessDate,observed_at observedAt
        FROM bw_inventory_daily_snapshot WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND id=UUID_TO_BIN(#{snapshot})
        """)
    HeaderRow header(@Param("tenant") String tenant, @Param("snapshot") String snapshot);

    @GuardedScope(tenant="tenant",operationPermissions="warehousing.coil.stockbalance:read_overview")
    @Select("""
        SELECT BIN_TO_UUID(product_id) productId,BIN_TO_UUID(unit_id) unitId,on_hand_quantity onHand,pending_quantity pending
        FROM bw_inventory_daily_snapshot_line WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND snapshot_id=UUID_TO_BIN(#{snapshot})
        ORDER BY product_id,unit_id LIMIT 51 OFFSET #{offset}
        """)
    List<LineRow> lines(@Param("tenant") String tenant, @Param("snapshot") String snapshot, @Param("offset") int offset);

    @GuardedScope(tenant="tenant",serviceOperation="system.warehousing.inventorysnapshot:capture",serviceKeys={"warehouse","day"})
    @Insert("""
        INSERT INTO bw_inventory_daily_snapshot(id,tenant_id,warehouse_id,business_date,observed_at)
        VALUES(UUID_TO_BIN(#{id}),UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{warehouse}),CAST(#{day} AS DATE),CURRENT_TIMESTAMP(6))
        ON DUPLICATE KEY UPDATE id=id,updated_by=updated_by,updated_at=updated_at
        """)
    int insert(@Param("tenant") String tenant, @Param("warehouse") String warehouse, @Param("day") String day,
               @Param("id") String id);

    @GuardedScope(tenant="tenant",serviceOperation="system.warehousing.inventorysnapshot:capture",serviceKeys={"warehouse","day"})
    @Select("""
        SELECT BIN_TO_UUID(id) id,observed_at observedAt FROM bw_inventory_daily_snapshot
        WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND warehouse_id=UUID_TO_BIN(#{warehouse}) AND business_date=CAST(#{day} AS DATE)
        FOR UPDATE
        """)
    SnapshotRow find(@Param("tenant") String tenant, @Param("warehouse") String warehouse, @Param("day") String day);

    /** 同一已校验自然键的主记录必须存在；不接收任意明细父记录。 */
    @GuardedScope(tenant="tenant",serviceOperation="system.warehousing.inventorysnapshot:capture",serviceKeys={"warehouse","day"})
    @Insert("""
        INSERT INTO bw_inventory_daily_snapshot_line(id,tenant_id,snapshot_id,product_id,unit_id,on_hand_quantity,pending_quantity)
        SELECT UUID_TO_BIN(#{lineId}),s.tenant_id,s.id,UUID_TO_BIN(#{product}),UUID_TO_BIN(#{unit}),#{onHand},#{pending}
        FROM bw_inventory_daily_snapshot s
        WHERE s.tenant_id=UUID_TO_BIN(#{tenant}) AND s.warehouse_id=UUID_TO_BIN(#{warehouse}) AND s.business_date=CAST(#{day} AS DATE)
          AND s.id=UUID_TO_BIN(#{snapshot})
        """)
    int insertLine(@Param("tenant") String tenant, @Param("warehouse") String warehouse, @Param("day") String day,
                   @Param("snapshot") String snapshot, @Param("lineId") String lineId, @Param("product") String product,
                   @Param("unit") String unit, @Param("onHand") BigDecimal onHand, @Param("pending") BigDecimal pending);
}
