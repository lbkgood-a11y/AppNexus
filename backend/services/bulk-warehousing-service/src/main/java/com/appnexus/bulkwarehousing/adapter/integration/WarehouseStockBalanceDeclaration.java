package com.appnexus.bulkwarehousing.adapter.integration;

import com.appnexus.bulkwarehousing.api.WarehouseBalances;
import com.appnexus.bulkwarehousing.api.WarehouseInventorySnapshotUseCase;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 入仓通知、库存总览和库存快照的唯一对象声明，复用已有数据资源及授权。 */
public final class WarehouseStockBalanceDeclaration implements com.appnexus.contracts.businessobject.ObjectFieldRoutes.Provider {
    private static final com.appnexus.contracts.businessobject.ObjectFieldRoutes FIELDS=
            com.appnexus.contracts.businessobject.ObjectFieldRoutes.load(WarehouseStockBalanceDeclaration.class,"BulkWarehouseStockBalance");
    /** @return 此对象内置的字段来源和真实入口逐操作约束 */
    @Override public com.appnexus.contracts.businessobject.ObjectFieldRoutes fieldRoutes(){return FIELDS;}

  /** {@inheritDoc} */
  @Override public Descriptor descriptor() {
    var document=com.appnexus.contracts.businessobject.DedicatedOperations.operation(WarehouseBalances.OBJECT,
        "read_document","查询入仓通知","Read inbound notice",WarehouseBalances.READ_PERMISSION,
        WarehousingPage.queryPage("inbound-notices","入仓通知单","Inbound notices",
            "/api/bulk-warehouse-documents/INBOUND_NOTICE/{documentNo}"));
    var noticeList=com.appnexus.contracts.businessobject.DedicatedOperations.operation(WarehouseBalances.OBJECT,
        "list_inbound_notices","查询入仓通知列表","List inbound notices",WarehouseBalances.READ_PERMISSION,
        WarehousingPage.queryPage("inbound-notices","入仓通知列表","Inbound notice list","/api/bulk-inbound-notices"));
    var overview=com.appnexus.contracts.businessobject.DedicatedOperations.operation(WarehouseBalances.OBJECT,
        "read_overview","库存总览","Inventory overview",WarehouseBalances.OVERVIEW_PERMISSION,
        new PageOperation("warehousing/inventory-overview","/warehousing/inventory-overview",
            "库存总览","Inventory overview","GET","/api/bulk-warehouse-inventory"));
    var snapshot = com.appnexus.contracts.businessobject.DedicatedOperations.operation("BulkWarehouseStockBalance",
        "read_daily_snapshot","读取库存日快照","Read daily inventory snapshot",WarehouseBalances.OVERVIEW_PERMISSION,
        new PageOperation("configuration/scheduled-tasks","/configuration/scheduled-tasks",
            "库存日快照","Inventory snapshot","GET","/api/bulk-warehouse-inventory-snapshots/{id}"));
    var captureCode = "capture_daily_snapshot";
    var capture = new Operation(captureCode,"采集库存日快照","Capture daily inventory snapshot",
        WarehouseInventorySnapshotUseCase.AUTHORITY,WarehouseInventorySnapshotUseCase.OPERATION,null,List.of(),
        new InteractionContract(WarehouseInventorySnapshotUseCase.OPERATION,1,WarehouseBalances.OBJECT,captureCode,
            "采集库存日快照","Capture daily inventory snapshot",InteractionContract.Trigger.SCHEDULE,List.of()));
    return new Descriptor(WarehouseBalances.OBJECT,"在库货权余额","On-hand title balance","bulk-warehousing",
        1,Category.TRANSACTION,List.of(),List.of(overview,document,noticeList,capture,snapshot),new DataAccess("TENANT",List.of(
            new DataResource(WarehouseBalances.RESOURCE,"","在库货权余额","On-hand title balance",List.of())),
        Map.of("read_overview",Set.of("ALL"),"read_document",Set.of("ALL"),"list_inbound_notices",Set.of("ALL"))));
  }
}
