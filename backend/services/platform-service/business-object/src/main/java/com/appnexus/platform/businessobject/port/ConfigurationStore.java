package com.appnexus.platform.businessobject.port;

/**
 * 业务对象配置聚合输出端口。
 * <p>组合目录治理（{@link CatalogGovernancePort}）、租户绑定（{@link TenantBindingPort}）、
 * 扩展属性与协作运行（{@link ExtensionStudioPort}）及同步创建/并行编排（{@link OrchestrationPersistencePort}）
 * 四个高内聚持久化子端口；用例服务按自身职责仅依赖对应的窄端口，持久化适配器一次性装配实现本聚合端口。
 * <p>租户与账号均由应用授权后传入；所有写入及行锁必须参与同一用例事务。
 */
public interface ConfigurationStore
    extends CatalogGovernancePort, TenantBindingPort, ExtensionStudioPort, OrchestrationPersistencePort {
}
