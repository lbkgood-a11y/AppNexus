package com.appnexus.supplychain.project.api.project;

/** 业务项目自动到期定时用例公开入口，供调度器调用，不暴露 HTTP。 */
public interface ExpireProjectsUseCase {
    /** 定时扫描技术操作许可编码。 */
    String AUTHORITY = "system.supplychain.project.expire";
    /** 业务对象声明中的定时操作标识。 */
    String OPERATION = "TradeProject.expire";

    /**
     * 扫描所有存在到期生效项目的租户，并按租户业务时区当日推进过期项目状态为 {@code EXPIRED}。
     *
     * @return 本轮实际推进为已过期的项目条数
     */
    int expireDueProjects();
}
