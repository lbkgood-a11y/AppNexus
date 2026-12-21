package com.appnexus.masterdata.api.masterdata;

import com.appnexus.contracts.operation.ReferenceNames;
import com.appnexus.platform.tenant.VerifiedTenantContext;

/** 主数据批量名称公开端口；远程实现须复核同一租户、主体、行范围与字段可见性。 */
public interface MasterDataReferenceNames extends ReferenceNames.Source<VerifiedTenantContext> {
    String WAREHOUSE="warehouse";
    String PARTNER="partner";
    String ACTIVE_WAREHOUSE="active-warehouse";
    String ACTIVE_PARTNER="active-partner";
    /** 已启用、具有 CUSTOMER 角色且在客商读取范围内的业务伙伴。 */
    String ACTIVE_CUSTOMER="active-customer";
    /** 已启用、具有 SUPPLIER 角色且在客商读取范围内的业务伙伴。 */
    String ACTIVE_SUPPLIER="active-supplier";
    String PRODUCT="product";
    String AREA="storage-area";
    String LOCATION="storage-location";
    String PRODUCT_UNIT="product-unit";
    String SPECIFICATION="product-specification";
    String SKU="product-sku";
    String SKU_SPECIFICATION="product-sku-specification";
    /** 核算组名称，含停用；用于已生效协议、修订快照及历史单据展示。 */
    String ACCOUNTING_GROUP="accounting-group";
    /** 启用中的核算组，用于协议草稿与提交审批前的可用性校验。 */
    String ACTIVE_ACCOUNTING_GROUP="active-accounting-group";

    /**
     * 商品与计量单位配对键。
     *
     * @param productId 商品 UUID
     * @param unitId 计量单位 UUID
     */
    record ProductUnitCheck(java.util.UUID productId, java.util.UUID unitId) {}

    /**
     * 校验商品与计量单位的归属及兼容关系；当商品未配置基础单位时只校验单位可用且已启用。
     *
     * @param context 可信租户和成员
     * @param productUnits 需要核验的商品与单位配对集合
     * @return 不兼容或不可用的配对列表；全部兼容返回空列表
     */
    default java.util.List<ProductUnitCheck> incompatibleProductUnits(
            VerifiedTenantContext context, java.util.Collection<ProductUnitCheck> productUnits) {
        return java.util.List.of();
    }
}
