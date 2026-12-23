/**
 * 供应链业务项目组合装配包。
 *
 * <p>职责：在单体应用中显式注册业务项目子域的全部 Bean 与 Web 控制器。
 * 依赖边界：允许依赖 Spring 装配注解及本子域各层类型；禁止依赖其他业务服务内部实现。
 * 状态：阶段 1 正式实现。</p>
 */
package com.appnexus.supplychain.project.bootstrap;
