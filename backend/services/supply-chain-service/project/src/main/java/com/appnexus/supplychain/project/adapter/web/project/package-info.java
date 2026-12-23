/**
 * 供应链业务项目 Web 适配器包。
 *
 * <p>职责：承载 {@code TradeProjectController}，映射 HTTP 路由、操作绑定、幂等键、响应引用名称与稳定错误体。
 * 依赖边界：允许依赖 JDK、Spring Web、平台安全/操作契约、本子域 {@code api.project}；
 * 禁止依赖本子域 {@code application}、{@code domain}、{@code adapter.persistence} 包。
 * 状态：阶段 1 正式实现。</p>
 */
package com.appnexus.supplychain.project.adapter.web.project;
