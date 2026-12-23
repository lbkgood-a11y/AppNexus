/**
 * 供应链业务项目持久化适配器包（MyBatis + 统一行范围注入）。
 *
 * <p>职责：实现 {@code application.project} 中定义的全部读、写、审批、引用、到期扫描输出端口及 {@code DataAccessExecutor}。
 * 依赖边界：允许依赖 JDK、MyBatis、Spring 事务注解、平台授权与 {@code mybatis-scope}、本子域 {@code api/application/domain}；
 * 禁止依赖 Web 控制器、工作流引擎内部实现及其他业务服务自有表。
 * 状态：阶段 1 正式实现。</p>
 */
package com.appnexus.supplychain.project.adapter.persistence.project;
