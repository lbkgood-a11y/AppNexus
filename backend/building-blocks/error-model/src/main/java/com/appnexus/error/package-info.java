/**
 * 职责为提供跨模块统一抛出入口和结构化错误定义。
 * 依赖边界仅允许 JDK；公开 AppException、ProtocolRejection 及其定义，禁止依赖业务模块、HTTP、日志或翻译框架。
 * 当前已接入持久化、工作流、打印、主数据及组合应用 MVC，其他模块按用例迁移。
 */
package com.appnexus.error;
