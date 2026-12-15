package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.agreement.domain.Agreement;
import java.util.UUID;
import java.util.function.Consumer;

/** 草稿删除持久化端口。命令必须在同一事务中校验范围、锁定、验证状态和移除从属内容。 */
public interface AgreementDraftDeletion {
    /** @param plan 本次删除的权威许可计划 @param id 协议 UUID @param version 并发依据
     * @param validate 应用层提供的纯领域校验，在锁内执行且失败时回滚 */
    void remove(AccessPlan plan, UUID id, long version, Consumer<Agreement> validate);
}
