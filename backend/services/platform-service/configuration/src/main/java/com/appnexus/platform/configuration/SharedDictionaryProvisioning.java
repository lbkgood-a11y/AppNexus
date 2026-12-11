package com.appnexus.platform.configuration;

import java.util.UUID;

/** 配置上下文提供的租户开通协作边界，调用方须持有开通事务。 */
public interface SharedDictionaryProvisioning {
    /**
     * 在创建租户主记录前锁定共享目录，防止平台并发发布遗漏该租户。
     * @param actor 可信且拥有租户开通权限的平台账号
     */
    void lockCatalog(UUID actor);

    /**
     * 同事务初始化新租户的共享字典及基础项。
     * @param tenant 当前开通事务创建的租户
     * @param actor 可信开通账号
     */
    void inherit(UUID tenant, UUID actor);
}
