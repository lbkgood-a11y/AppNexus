package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.supplychain.agreement.api.agreement.ExpireAgreementsUseCase;
import com.appnexus.supplychain.agreement.application.agreement.AgreementExpiryStore;
import com.appnexus.supplychain.agreement.domain.Agreement;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 协议自动到期扫描的 MyBatis 存储实现。
 *
 * <p>候选租户扫描与每个分批更新均在独立短事务内签发系统操作许可并立即提交，
 * 确保行锁只覆盖单批至多 200 条协议且单租户异常不影响其他租户。</p>
 */
public class MyBatisAgreementExpiryStore implements AgreementExpiryStore {
    private static final UUID SCAN_SCOPE = new UUID(0L, 0L);

    private final AgreementExpiryMapper mapper;
    private final ScopedWriteGate gate;
    private final TransactionTemplate readTransaction;
    private final TransactionTemplate batchTransaction;

    /**
     * @param mapper 到期扫描固定语句
     * @param gate 同事务系统操作许可门禁
     * @param transactionManager 与协议业务表共用的数据源事务管理器
     */
    public MyBatisAgreementExpiryStore(AgreementExpiryMapper mapper, ScopedWriteGate gate,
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
            gate.authorizeServiceRead(SCAN_SCOPE, ExpireAgreementsUseCase.AUTHORITY,
                    List.of(AgreementExpiryMapper.SCAN_KEY), () -> {
                        authorize.run();
                        return true;
                    });
            return mapper.candidateTenants(SCAN_SCOPE.toString(), AgreementExpiryMapper.SCAN_KEY);
        });
        return rows == null ? List.of() : rows.stream()
                .map(row -> new TenantTarget(UUID.fromString((String) row.get("tenantId")),
                        AgreementRows.instant(row.get("databaseNow"))))
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public int expireBatch(UUID tenantId, LocalDate today, int limit, Runnable authorize,
                           Function<Candidate, Agreement> transition) {
        if (limit < 1 || limit > BATCH_SIZE) {
            throw new IllegalArgumentException("到期扫描单批上限必须在 1 至 " + BATCH_SIZE + " 之间");
        }
        String tenant = tenantId.toString();
        String day = today.toString();
        Integer updated = batchTransaction.execute(status -> {
            gate.authorizeServiceOperation(tenantId, ExpireAgreementsUseCase.AUTHORITY, List.of(day), () -> {
                authorize.run();
                return true;
            });
            var rows = mapper.lockDueBatch(tenant, day, limit);
            int count = 0;
            for (var row : rows) {
                UUID id = UUID.fromString((String) row.get("id"));
                Agreement current = AgreementRows.state(row);
                LocalDate expiryDate = AgreementRows.date(row.get("expiryDate"));
                Agreement next = transition.apply(new Candidate(id, current, expiryDate));
                if (next.status() == Agreement.Status.EXPIRED && next.version() == current.version() + 1) {
                    count += mapper.markExpired(tenant, day, id.toString(), current.version());
                }
            }
            return count;
        });
        return updated == null ? 0 : updated;
    }
}
