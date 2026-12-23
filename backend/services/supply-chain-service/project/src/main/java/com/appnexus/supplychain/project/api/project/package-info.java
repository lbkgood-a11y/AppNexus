/**
 * 供应链业务项目子域唯一对外公开契约包。
 *
 * <p>职责：向宿主 Web 适配层、下游合同子域及定时调度器提供稳定的查询、写入、引用与到期用例接口及 DTO。
 * 公开边界：对外仅暴露本包接口与记录类型；允许依赖 JDK 标准库、平台公开租户上下文与对象拒绝契约。
 * 禁止依赖：本子域的 {@code application}、{@code domain}、{@code adapter} 包，以及其他业务服务内部实现。
 * 状态：阶段 1 正式实现。</p>
 */
package com.appnexus.supplychain.project.api.project;
