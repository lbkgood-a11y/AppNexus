package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.supplychain.agreement.api.agreement.ExpireAgreementsUseCase;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 协议自动到期扫描固定语句。
 *
 * <p>候选租户发现使用零值系统扫描作用域，租户内分批加锁与更新严格绑定目标租户和业务当日；
 * 使用 {@code FOR UPDATE OF a SKIP LOCKED} 避免多实例并发争用与长锁等待，更新人按系统执行语义置为 {@code NULL}。</p>
 */
@Mapper
@PlatformScoped(tables = {"agr_agreement", "agr_agreement_revision"})
public interface AgreementExpiryMapper {
    /** 候选租户扫描固定鉴别键，仅用于系统定时入口核验。 */
    String SCAN_KEY = "supply.agreement.expire";

    /**
     * 查询存在已生效且未处于审批中协议的候选租户标识，同时返回数据库当前 UTC 时间。
     *
     * @param tenant 固定零值扫描作用域 UUID
     * @param key 固定扫描鉴别键 {@link #SCAN_KEY}
     * @return 去重后的租户 UUID 及数据库 UTC 当前时间
     */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.expire",
            serviceKeys = {"key"}, serviceRead = true)
    @Select("""
            SELECT DISTINCT BIN_TO_UUID(a.tenant_id) tenantId, UTC_TIMESTAMP(6) databaseNow
            FROM agr_agreement a
            WHERE UUID_TO_BIN(#{tenant}) = 0x00000000000000000000000000000000
              AND #{key} = 'supply.agreement.expire'
              AND a.status = 'EFFECTIVE'
              AND (a.approval_state IS NULL OR a.approval_state <> 'SUBMITTED')
            ORDER BY tenantId
            """)
    List<Map<String, Object>> candidateTenants(@Param("tenant") String tenant, @Param("key") String key);

    /**
     * 在当前租户短事务内锁定一批已过失效日、未处于审批中的生效协议头。
     *
     * @param tenant 目标租户 UUID
     * @param today 租户业务时区当日，ISO 8601 日期格式
     * @param limit 单批最大条数，1–200
     * @return 已锁定的协议头及当前生效修订失效日
     */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.expire",
            serviceKeys = {"today"})
    @Select("SELECT " + AgreementQueryMapper.HEAD + ", r.expiry_date expiryDate"
            + " FROM agr_agreement a"
            + " JOIN agr_agreement_revision r ON r.tenant_id = a.tenant_id AND r.agreement_id = a.id"
            + "  AND r.id = a.current_revision_id"
            + " WHERE a.tenant_id = UUID_TO_BIN(#{tenant})"
            + "   AND a.status = 'EFFECTIVE'"
            + "   AND (a.approval_state IS NULL OR a.approval_state <> 'SUBMITTED')"
            + "   AND r.expiry_date < CAST(#{today} AS DATE)"
            + " ORDER BY a.id LIMIT #{limit}"
            + " FOR UPDATE OF a SKIP LOCKED")
    List<Map<String, Object>> lockDueBatch(@Param("tenant") String tenant, @Param("today") String today,
                                           @Param("limit") int limit);

    /**
     * 将已锁定且通过领域判定的协议推进为 {@code EXPIRED}。
     *
     * <p>保留 {@code pending_action} 与 {@code working_revision_id}（例如尚未提交的变更草稿），
     * 乐观锁版本递增 1，系统执行无实际账号故 {@code updated_by} 置为 {@code NULL}。</p>
     *
     * @param tenant 目标租户 UUID
     * @param today 租户业务时区当日，ISO 8601 日期格式
     * @param id 协议主键 UUID
     * @param version 锁定时读取的协议头乐观锁版本
     * @return 实际更新行数（0 或 1）
     */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.expire",
            serviceKeys = {"today"})
    @Update("""
            UPDATE agr_agreement
            SET status = 'EXPIRED',
                version = version + 1,
                updated_by = NULL,
                updated_at = CURRENT_TIMESTAMP(6)
            WHERE tenant_id = UUID_TO_BIN(#{tenant})
              AND id = UUID_TO_BIN(#{id})
              AND version = #{version}
              AND status = 'EFFECTIVE'
              AND (approval_state IS NULL OR approval_state <> 'SUBMITTED')
              AND EXISTS (
                SELECT 1 FROM agr_agreement_revision r
                WHERE r.tenant_id = UUID_TO_BIN(#{tenant})
                  AND r.agreement_id = UUID_TO_BIN(#{id})
                  AND r.id = current_revision_id
                  AND r.expiry_date < CAST(#{today} AS DATE)
              )
            """)
    int markExpired(@Param("tenant") String tenant, @Param("today") String today,
                    @Param("id") String id, @Param("version") long version);
}
