package com.appnexus.platform.persistence.configuration;

import com.appnexus.platform.configuration.ScheduledTaskCatalogManagement.*;
import com.appnexus.platform.configuration.ScheduledTaskManagement.Rejected;
import com.appnexus.platform.configuration.ScheduledTaskManagement.Rejection;
import com.appnexus.platform.configuration.port.ScheduledTaskCatalogRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 平台任务目录的同库事务与持久化转换，写入由 Mapper 消费平台统一权限。 */
@Repository
public class MyBatisScheduledTaskCatalogRepository implements ScheduledTaskCatalogRepository {
    private final ScheduledTaskCatalogMapper mapper;
    private final TransactionTemplate transactions;

    /** @param manager 与目录、开放关系及审计字段共用的事务管理器 */
    public MyBatisScheduledTaskCatalogRepository(ScheduledTaskCatalogMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.transactions = new TransactionTemplate(manager);
    }

    @Override
    public <T> T transaction(Supplier<T> work) {
        try {
            return transactions.execute(status -> work.get());
        } catch (DuplicateKeyException conflict) {
            throw new Rejected(Rejection.CONFLICT);
        }
    }

    @Override
    public List<Entry> list(UUID actor, int offset) {
        return mapper.list(actor.toString(), offset).stream().map(MyBatisScheduledTaskCatalogRepository::entry).toList();
    }

    @Override
    public Optional<Entry> find(UUID actor, UUID id) {
        return Optional.ofNullable(mapper.find(actor.toString(), id.toString())).map(MyBatisScheduledTaskCatalogRepository::entry);
    }

    @Override
    public List<UUID> openTenants(UUID actor, UUID id) {
        return mapper.openTenants(actor.toString(), id.toString()).stream().map(UUID::fromString).toList();
    }

    @Override
    public Entry insert(UUID actor, Draft draft) {
        var id = UUID.randomUUID();
        mapper.insert(actor.toString(), id.toString(), draft);
        return find(actor, id).orElseThrow();
    }

    @Override
    public boolean update(UUID actor, UUID id, long revision, boolean enabled) {
        return mapper.update(actor.toString(), id.toString(), revision, enabled) == 1;
    }

    @Override
    public boolean setTenantOpen(UUID actor, UUID id, UUID tenant, boolean open) {
        return mapper.setTenantOpen(actor.toString(), id.toString(), tenant.toString(), UUID.randomUUID().toString(), open) > 0;
    }

    private static Entry entry(ScheduledTaskCatalogMapper.CatalogPo row) {
        return new Entry(UUID.fromString(row.id()), new Draft(row.code(), row.nameZh(), row.nameEn(), row.targetKey()),
            row.enabled(), row.revision());
    }
}
