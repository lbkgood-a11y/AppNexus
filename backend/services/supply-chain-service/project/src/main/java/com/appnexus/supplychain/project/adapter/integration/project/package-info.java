/**
 * 供应链业务项目外部与平台集成适配器包。
 *
 * <p>职责：承载 {@code TradeProjectDeclaration} 唯一声明（含 {@code ObjectFieldRoutes.Provider}）、
 * 主数据/组织/字典/时区公开端口适配及定时到期调度触发器。
 * 依赖边界：允许依赖 JDK、Spring 调度注解、主数据公开 {@code api}、平台公开契约、本子域 {@code api/application}；
 * 禁止依赖主数据内部实现、工作流引擎内部实现及其他服务自有表。
 * 状态：阶段 1 正式实现。</p>
 */
package com.appnexus.supplychain.project.adapter.integration.project;
