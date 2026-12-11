package com.appnexus.platform.configuration;

import com.appnexus.platform.configuration.internal.application.scheduledtask.ScheduledTaskCatalogService;
import com.appnexus.platform.configuration.port.ScheduledTaskCatalogRepository;
import java.util.List;
import java.util.UUID;

/** 平台任务目录的维护入口，租户计划继续通过租户用例引用目录。 */
public interface ScheduledTaskCatalogManagement {
    /** 目录初始化参数。编码为 1–96 位小写 ASCII，目标必须已注册。 */
    record Draft(String code, String nameZh, String nameEn, String targetKey) {}

    /** 平台目录行。修订号从 1 开始，开放关系变化与状态变化共同推进它。 */
    record Entry(UUID id, Draft draft, boolean enabled, long revision) {}

    /** @return 从指定偏移读取至多 50 个目录项 */
    List<Entry> list(UUID actor, int offset);

    /** @return 新建且停用的目录项 */
    Entry create(UUID actor, Draft draft);

    /** @return 更新状态后的目录项，旧修订号拒绝写入 */
    Entry setEnabled(UUID actor, UUID id, long revision, boolean enabled);

    /** @return 更新指定租户的开放状态后的目录项，旧修订号拒绝写入 */
    Entry setTenantOpen(UUID actor, UUID id, long revision, UUID tenant, boolean open);

    /** @return 指定目录当前已开放的租户 UUID 集合 */
    List<UUID> openTenants(UUID actor, UUID id);

    /** @return 使用平台统一权限存储端口的目录用例 */
    static ScheduledTaskCatalogManagement create(ScheduledTaskCatalogRepository repository) {
        return new ScheduledTaskCatalogService(repository);
    }
}
