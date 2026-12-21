package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.supplychain.agreement.domain.Agreement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * 协议到期扫描的持久化输出端口。
 *
 * <p>候选租户发现与租户内分批锁定更新均通过固定 SQL 与系统准入许可执行；
 * 每批在独立短事务内锁定最多 {@link #BATCH_SIZE} 条记录，避免长事务与跨实例锁等待。</p>
 */
public interface AgreementExpiryStore {
    /** 单租户单批最多处理的到期候选条数，单位：条，固定上限 200。 */
    int BATCH_SIZE = 200;

    /**
     * 候选租户及同次扫描读取到的数据库 UTC 时间。
     *
     * @param tenantId 目标租户 UUID
     * @param databaseNow 数据库生成 UTC 当前时间
     */
    record TenantTarget(UUID tenantId, Instant databaseNow) {
    }

    /**
     * 已锁定的一条到期候选协议快照。
     *
     * @param id 协议主键 UUID
     * @param head 当前协议头状态
     * @param expiryDate 当前生效修订的业务失效日（含当日）
     */
    record Candidate(UUID id, Agreement head, LocalDate expiryDate) {
    }

    /**
     * 查询当前存在生效且未处于审批中协议的租户标识集合。
     *
     * @param authorize 同事务内复核固定计划任务操作准入的回调
     * @return 去重后的候选租户及数据库 UTC 当前时间列表
     */
    List<TenantTarget> candidateTenants(Runnable authorize);

    /**
     * 在单个独立短事务内锁定本租户最多 {@code limit} 条已过失效日的生效协议，
     * 经领域模型计算新状态后落库推进为 {@code EXPIRED}。
     *
     * @param tenantId 目标可信租户 UUID
     * @param today 按该租户业务时区计算的业务当日
     * @param limit 单批最大锁定条数，范围 1 至 {@link #BATCH_SIZE}
     * @param authorize 同事务内复核固定计划任务操作准入的回调
     * @param transition 领域状态转换函数，输入锁定候选，返回转换后的协议状态
     * @return 本批实际完成到期更新的协议行数；为 0 表示本租户当前已无更多可领取的到期协议
     */
    int expireBatch(UUID tenantId, LocalDate today, int limit, Runnable authorize,
                    Function<Candidate, Agreement> transition);
}
