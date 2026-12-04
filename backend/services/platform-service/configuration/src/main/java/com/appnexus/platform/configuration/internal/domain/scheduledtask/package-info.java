/**
 * 职责：维护租户定时任务的单次、固定间隔与每日固定当地时间触发规则。
 * 边界：仅依赖 JDK，供配置上下文内部用例复用，禁止依赖 Web、持久化或调度框架。
 * 本包无对外 API，运行接入由应用用例负责。
 */
package com.appnexus.platform.configuration.internal.domain.scheduledtask;
