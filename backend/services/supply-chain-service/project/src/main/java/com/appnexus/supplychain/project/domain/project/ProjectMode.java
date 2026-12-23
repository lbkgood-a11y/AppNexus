package com.appnexus.supplychain.project.domain.project;

/**
 * 业务项目运行模式。
 */
public enum ProjectMode {
    /** 以购定销。 */
    BUY_FOR_SALE,
    /** 以销定购。 */
    SALE_FOR_BUY,
    /** 统购分销。 */
    CENTRAL_DIST
}
