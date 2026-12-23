/**
 * 职责与边界：纯业务对象配置与编排应用用例；按子域拆分为目录治理（{@code CatalogGovernanceService}）、
 * 租户绑定（{@code TenantBindingService}）、就绪诊断（{@code ReadinessDiagnosticsService}）、
 * 扩展属性（{@code ExtensionStudioService}）、跨对象协作（{@code RecordLinkService}）、
 * 同步创建（{@code CreationPlanService}）与并行编排（{@code ParallelOperationPlanService}），
 * 仅依赖公开契约、窄输出端口与内部领域规则，禁止依赖技术框架与数据库实现。
 * <p>当前状态：对象能力已归入平台上下文；本包说明不代表其他存量模块完成迁移。
 */
package com.appnexus.platform.businessobject.internal.application.configuration;
