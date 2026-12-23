package com.appnexus.supplychain.project.domain.project;

/**
 * 项目规划明细类别编码。显式覆盖 PUR110、PUR120、PUR121 与 SALE110、SALE120，
 * 消除旧实现遗漏代理进口（PUR121）的缺陷。
 */
public enum ProjectDetailCategory {
    /** 内贸采购明细。 */
    PUR110(true),
    /** 外贸进口明细。 */
    PUR120(true),
    /** 代理进口明细。 */
    PUR121(true),
    /** 内贸销售明细。 */
    SALE110(false),
    /** 外贸出口明细。 */
    SALE120(false);

    private final boolean purchase;

    ProjectDetailCategory(boolean purchase) {
        this.purchase = purchase;
    }

    /** @return 是否为采购明细类别 */
    public boolean isPurchase() {
        return purchase;
    }

    /** @return 是否为销售明细类别 */
    public boolean isSale() {
        return !purchase;
    }

    /**
     * 将采购类别映射为复制到销售明细时的默认销售类别。
     * 外贸/代理进口默认映射外贸出口 {@link #SALE120}，内贸采购默认映射内贸销售 {@link #SALE110}。
     *
     * @return 默认销售明细类别
     */
    public ProjectDetailCategory defaultSaleCategory() {
        return this == PUR110 ? SALE110 : SALE120;
    }
}
