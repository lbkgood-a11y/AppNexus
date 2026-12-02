/**
 * 职责：执行合作方字典查询、合作方引用和平台共享字典用例，复用统一授权和配置上下文输出端口。
 * <p>依赖边界：业务层仅依赖稳定公开契约和 JDK，技术实现通过输出端口接入。调用方使用配置上下文公开契约。
 * <p>当前状态：边界迁移中，待全量统一验证。
 */
package com.appnexus.platform.configuration.internal.application.dictionary;
