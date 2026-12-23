package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 业务项目自动到期扫描 SQL 映射（零值系统扫描作用域 + {@code FOR UPDATE OF p SKIP LOCKED}）。
 */
@Mapper
@PlatformScoped(tables = {"prj_project", "prj_project_revision"})
public interface ProjectExpiryMapper {
    /** 候选租户扫描固定鉴别键。 */
    String SCAN_KEY = "supply.project.expire";

    /** 查询存在待扫描生效项目的候选租户。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.expire",
            serviceKeys = {"key"}, serviceRead = true)
    @Select("""
            SELECT DISTINCT BIN_TO_UUID(p.tenant_id) tenantId, UTC_TIMESTAMP(6) databaseNow
            FROM prj_project p
            WHERE UUID_TO_BIN(#{tenant}) = 0x00000000000000000000000000000000
              AND #{key} = 'supply.project.expire'
              AND p.status = 'EFFECTIVE'
              AND (p.approval_state IS NULL OR p.approval_state <> 'SUBMITTED')
            ORDER BY tenantId
            """)
    List<Map<String, Object>> candidateTenants(@Param("tenant") String tenant, @Param("key") String key);

    /** 锁定一批已过失效日的生效项目。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.expire",
            serviceKeys = {"today"})
    @Select("SELECT " + ProjectQueryMapper.HEAD + ", r.expiry_date expiryDate"
            + " FROM prj_project p"
            + " JOIN prj_project_revision r ON r.tenant_id = p.tenant_id AND r.project_id = p.id"
            + "  AND r.id = p.current_revision_id"
            + " WHERE p.tenant_id = UUID_TO_BIN(#{tenant})"
            + "   AND p.status = 'EFFECTIVE'"
            + "   AND (p.approval_state IS NULL OR p.approval_state <> 'SUBMITTED')"
            + "   AND r.expiry_date < CAST(#{today} AS DATE)"
            + " ORDER BY p.id LIMIT #{limit}"
            + " FOR UPDATE OF p SKIP LOCKED")
    List<Map<String, Object>> lockDueBatch(@Param("tenant") String tenant, @Param("today") String today,
                                           @Param("limit") int limit);

    /** 推进项目为 EXPIRED（保留待处理变更草稿，系统执行 updated_by = NULL）。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.expire",
            serviceKeys = {"today"})
    @Update("""
            UPDATE prj_project
            SET status = 'EXPIRED', version = version + 1,
                updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)
            WHERE tenant_id = UUID_TO_BIN(#{tenant})
              AND id = UUID_TO_BIN(#{id})
              AND version = #{version}
              AND status = 'EFFECTIVE'
              AND (approval_state IS NULL OR approval_state <> 'SUBMITTED')
              AND EXISTS (
                SELECT 1 FROM prj_project_revision r
                WHERE r.tenant_id = UUID_TO_BIN(#{tenant})
                  AND r.project_id = UUID_TO_BIN(#{id})
                  AND r.id = current_revision_id
                  AND r.expiry_date < CAST(#{today} AS DATE)
              )
            """)
    int markExpired(@Param("tenant") String tenant, @Param("today") String today,
                    @Param("id") String id, @Param("version") long version);
}
