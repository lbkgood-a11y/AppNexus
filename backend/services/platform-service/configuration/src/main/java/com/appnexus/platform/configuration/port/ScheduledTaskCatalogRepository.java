package com.appnexus.platform.configuration.port;

import com.appnexus.platform.configuration.ScheduledTaskCatalogManagement.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** 仅平台持久化适配器实现的目录存储，所有操作绑定认证平台账号。 */
public interface ScheduledTaskCatalogRepository {
    /** @return 同一事务内的结果，失败时状态、开放关系和修订一并回滚 */
    <T> T transaction(Supplier<T> work);
    /** @return 当前页目录 */
    List<Entry> list(UUID actor, int offset);
    /** @return 指定目录项 */
    Optional<Entry> find(UUID actor, UUID id);
    /** @return 当前开放租户 ID */
    List<UUID> openTenants(UUID actor, UUID id);
    /** @return 创建的目录项 */
    Entry insert(UUID actor, Draft draft);
    /** @return 版本匹配且完成修改时为真 */
    boolean update(UUID actor, UUID id, long revision, boolean enabled);
    /** @return 正常租户绑定成功时为真 */
    boolean setTenantOpen(UUID actor, UUID id, UUID tenant, boolean open);
}
