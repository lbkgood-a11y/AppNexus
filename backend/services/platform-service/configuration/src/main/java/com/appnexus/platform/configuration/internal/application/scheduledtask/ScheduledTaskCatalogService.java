package com.appnexus.platform.configuration.internal.application.scheduledtask;

import com.appnexus.platform.configuration.ScheduledTaskCatalogManagement;
import com.appnexus.platform.configuration.ScheduledTaskManagement.Rejected;
import com.appnexus.platform.configuration.ScheduledTaskManagement.Rejection;
import com.appnexus.platform.configuration.port.ScheduledTaskCatalogRepository;
import java.util.List;
import java.util.UUID;

/** 平台目录的校验和事务协调。首阶段开放已接通的数据库检查目标。 */
public final class ScheduledTaskCatalogService implements ScheduledTaskCatalogManagement {
    private final ScheduledTaskCatalogRepository repository;

    /** @param repository 受控同库目录存储 */
    public ScheduledTaskCatalogService(ScheduledTaskCatalogRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<Entry> list(UUID actor, int offset) {
        if (offset < 0) throw new Rejected(Rejection.INVALID);
        return repository.list(actor, offset);
    }

    @Override
    public Entry create(UUID actor, Draft draft) {
        if (draft == null || draft.code() == null || !draft.code().matches("[a-z0-9][a-z0-9._-]{0,95}")
                || !com.appnexus.platform.configuration.ScheduledTaskManagement.DATABASE_CHECK.equals(draft.targetKey())
                    && !com.appnexus.platform.configuration.ScheduledTaskManagement.INVENTORY_SNAPSHOT.equals(draft.targetKey())
                || !validName(draft.nameZh()) || !validName(draft.nameEn())) {
            throw new Rejected(Rejection.INVALID);
        }
        return repository.transaction(() -> repository.insert(actor, new Draft(draft.code(),
            draft.nameZh().strip(), draft.nameEn().strip(), draft.targetKey())));
    }

    @Override
    public Entry setEnabled(UUID actor, UUID id, long revision, boolean enabled) {
        return repository.transaction(() -> {
            changeState(actor, id, revision, enabled);
            return find(actor, id);
        });
    }

    @Override
    public Entry setTenantOpen(UUID actor, UUID id, long revision, UUID tenant, boolean open) {
        if (tenant == null) throw new Rejected(Rejection.INVALID);
        return repository.transaction(() -> {
            var entry = find(actor, id);
            // 先取得目录写锁并校验修订，租户变更失败时回滚修订。
            changeState(actor, id, revision, entry.enabled());
            if (!repository.setTenantOpen(actor, id, tenant, open)) throw new Rejected(Rejection.MISSING);
            return find(actor, id);
        });
    }

    @Override
    public List<UUID> openTenants(UUID actor, UUID id) {
        find(actor, id);
        return repository.openTenants(actor, id);
    }

    private void changeState(UUID actor, UUID id, long revision, boolean enabled) {
        if (!repository.update(actor, id, revision, enabled)) throw new Rejected(Rejection.CONFLICT);
    }

    private Entry find(UUID actor, UUID id) {
        return repository.find(actor, id).orElseThrow(() -> new Rejected(Rejection.MISSING));
    }

    private static boolean validName(String name) {
        return name != null && !name.isBlank() && name.strip().length() <= 120;
    }
}
