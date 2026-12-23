package com.appnexus.supplychain.project.domain.project;

/**
 * 业务项目形态。对应两个共享业务菜单：以销定购与以购定销（含统购分销）。
 */
public enum ProjectKind {
    /** 以销定购。 */
    SALE_FOR_BUY,
    /** 以购定销（含统购分销模式）。 */
    BUY_FOR_SALE
}
