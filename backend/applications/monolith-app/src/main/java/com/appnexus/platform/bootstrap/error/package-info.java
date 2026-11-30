/**
 * 职责为装配组合应用的 Servlet 错误响应和 MVC 结构化异常映射。
 * 依赖边界允许公共错误模型、Servlet、Spring MVC 和日志接口，仅为 Servlet 错误分派及 MVC 异常提供 HTTP 响应。
 * 本包已接入默认错误分派和结构化异常，禁止承载领域规则、授权判定和业务持久化。
 */
package com.appnexus.platform.bootstrap.error;
