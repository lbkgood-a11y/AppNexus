package com.appnexus.platform.persistence.configuration;

import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.configuration.SharedDictionaryProvisioning;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 租户开通事务内的共享字典继承适配器，只允许目标租户及真实平台开通账号写入。 */
@Component
public class MyBatisSharedDictionaryProvisioning implements SharedDictionaryProvisioning {
    private final DictionaryProvisioningMapper mapper;
    private final ScopedWriteGate gate;
    private final AccessAuthorization access;

    /** @param mapper 固定字典映射 @param gate 同事务范围门禁 @param access 权威平台准入 */
    public MyBatisSharedDictionaryProvisioning(DictionaryProvisioningMapper mapper, ScopedWriteGate gate,
            AccessAuthorization access) {
        this.mapper = mapper;
        this.gate = gate;
        this.access = access;
    }

    /** @param actor 已通过租户开通准入的平台账号，必须先于租户主记录取得目录锁 */
    @Transactional(propagation=Propagation.MANDATORY)
    @Override public void lockCatalog(UUID actor) {
        mapper.lockSharedCatalog(actor.toString());
    }

    /** @param tenant 本事务新开通的租户 @param actor 真实开通账号 */
    @Transactional(propagation=Propagation.MANDATORY)
    @Override public void inherit(UUID tenant, UUID actor) {
        String account = actor.toString();
        gate.authorizeServiceOperation(tenant, "dictionary-provisioning:inherit", List.of(account),
            () -> access.hasPermission(AccessAuthorization.Subject.platform(actor), "tenant:create"));
        mapper.inheritDictionaries(tenant.toString(), account);
        mapper.inheritItems(tenant.toString(), account);
        // 平台只允许追加到现存父项，层级无环；每次成功插入后才尝试下一级。
        while (mapper.inheritChildren(tenant.toString(), account) > 0) {
            // 同事务继续处理新插入父项的下一层。
        }
    }
}
