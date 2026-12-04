/**
 * 职责：协调平台目录维护、租户计划、事务及自动触发。
 * 边界：仅依赖本上下文领域及公开端口，禁止依赖 Web、数据库和调度框架。
 * 当前支持固定的应用内数据库检查，由组合根装配管理和进程内用例。
 */
package com.appnexus.platform.configuration.internal.application.scheduledtask;
