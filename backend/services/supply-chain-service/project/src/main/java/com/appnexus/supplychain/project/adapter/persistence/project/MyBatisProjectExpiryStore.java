package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.supplychain.project.api.project.ExpireProjectsUseCase;
import com.appnexus.supplychain.project.application.project.ProjectExpiryStore;
import com.appnexus.supplychain.project.domain.project.TradeProject;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 业务项目自动到期扫描持久化适配器。使用独立短事务签发系统许可并执行 {@code SKIP LOCKED} 批处理。
 */
public class MyBatisProjectExpiryStore implements ProjectExpiryStore {
    private static final UUID SCAN_SCOPE = new UUID(0L, 0L);

    private final ProjectExpiryMapper mapper;
    private final ScopedWriteGate gate;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate batchTransaction;

    /**
     * @param mapper 到期扫描 SQL 映射
     * @param gate 同事务系统操作许可门禁
     * @param transactionManager 数据源事务管理器
     */
    public MyBatisProjectExpiryStore(ProjectExpiryMapper mapper, ScopedWriteGate gate,
                                     PlatformTransactionManager transactionManager) {
        this.mapper = Objects.requireNonNull(mapper);
        this.gate = Objects.requireNonNull(gate);
        this.readTransaction = new TransactionTemplate(Objects.requireNonNull(transactionManager));
        this.readTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.readTransaction.setReadOnly(true);
        this.batchTransaction = new TransactionTemplate(transactionManager);
        this.batchTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** {@inheritDoc} */
    @Override
    public List<TenantTarget> candidateTenants(Runnable authorize) {
        var rows = readTransaction.execute(status -> {
            gate.authorizeServiceRead(SCAN_SCOPE, ExpireProjectsUseCase.AUTHORITY,
                    List.of(ProjectExpiryMapper.SCAN_KEY), () -> {
                        authorize.run();
                        return true;
                    });
            return mapper.candidateTenants(SCAN_SCOPE.toString(), ProjectExpiryMapper.SCAN_KEY);
        });
        return rows == null ? List.of() : rows.stream()
                .map(row -> new TenantTarget(UUID.fromString((String) row.get("tenantId")),
                        ProjectRows.instant(row.get("databaseNow"))))
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public int expireBatch(UUID tenantId, LocalDate today, int limit, Runnable authorize,
                           Function<Candidate, TradeProject> transition) {
        if (limit < 1 || limit > BATCH_SIZE) {
            throw new IllegalArgumentException("到期扫描单批上限必须在 1 至 " + BATCH_SIZE + " 之间");
        }
        String tenant = tenantId.toString();
        String day = today.toString();
        Integer updated = batchTransaction.execute(status -> {
            gate.authorizeServiceOperation(tenantId, ExpireProjectsUseCase.AUTHORITY, List.of(day), () -> {
                authorize.run();
                return true;
            });
            var rows = mapper.lockDueBatch(tenant, day, limit);
            int count = 0;
            for (var row : rows) {
                UUID id = UUID.fromString((String) row.get("id"));
                TradeProject current = ProjectRows.state(row);
                LocalDate expiry = ProjectRows.date(row.get("expiryDate"));
                TradeProject next = transition.apply(new Candidate(id, current, expiry));
                if (next.status() == TradeProject.Status.EXPIRED && next.version() == current.version() + 1) {
                    count += mapper.markExpired(tenant, day, id.toString(), current.version());
                }
            }
            return count;
        });
        return updated == null ? 0 : updated;
    }
}
