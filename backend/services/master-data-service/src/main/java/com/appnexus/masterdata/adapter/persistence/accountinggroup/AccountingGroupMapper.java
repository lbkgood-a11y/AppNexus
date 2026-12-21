package com.appnexus.masterdata.adapter.persistence.accountinggroup;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.TenantAggregateScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 核算组固定多表 Mapper；全部查询绑定可信租户与公共行范围谓词，写入绑定 ScopedWriteGate。
 */
@Mapper
@TenantAggregateScoped(
        requireTenantMatch = true,
        tables = {"md_accounting_group", "md_accounting_group_department"},
        statements = {
            "listVisible", "findVisible", "allVisibleTree", "listDepartments",
            "querySelectable", "countSelectable", "findDefaultForDepartment", "countSelectableByIds",
            "lockTreeMeta", "lockTarget", "verifyScope",
            "insertGroup", "updateGroup", "updateNodeDepth", "updateStatus",
            "deleteDepartmentsByIds", "clearOtherDefault", "insertDepartment", "touchVersion"
        })
public interface AccountingGroupMapper {
    String GROUP_COLUMNS = "BIN_TO_UUID(g.id) id, BIN_TO_UUID(g.parent_id) parentId, g.depth depth,"
            + " g.code code, g.name name, BIN_TO_UUID(g.organization_id) organizationId,"
            + " g.remarks remarks, g.enabled enabled, g.version version,"
            + " EXISTS(SELECT 1 FROM md_accounting_group c WHERE c.tenant_id = g.tenant_id AND c.parent_id = g.id) hasChildren";

    /**
     * 按父节点、根标识及状态分页条件查询当前授权范围内的核算组。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = "read")
    @Select({"<script>",
        "SELECT ", GROUP_COLUMNS, " FROM md_accounting_group g",
        " WHERE g.tenant_id = #{__verifiedTenant}",
        "<if test='rootOnly'> AND g.parent_id IS NULL</if>",
        "<if test='!rootOnly and parentId != null'> AND g.parent_id = UUID_TO_BIN(#{parentId})</if>",
        "<if test='enabled != null'> AND g.enabled = #{enabled}</if>",
        " /*appnexus-bind:access*/",
        " ORDER BY g.depth, g.code",
        "</script>"})
    List<Map<String, Object>> listVisible(@Param("__verifiedTenant") byte[] tenant,
                                          @Param("parentId") String parentId,
                                          @Param("rootOnly") boolean rootOnly,
                                          @Param("enabled") Boolean enabled,
                                          @Param("access") Predicate access);

    /**
     * 读取当前授权范围内所有可见节点（用于构建全路径名称与关键字命中祖先展开）。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = "read")
    @Select("SELECT " + GROUP_COLUMNS + " FROM md_accounting_group g"
            + " WHERE g.tenant_id = #{__verifiedTenant} /*appnexus-bind:access*/ ORDER BY g.depth, g.code")
    List<Map<String, Object>> allVisibleTree(@Param("__verifiedTenant") byte[] tenant, @Param("access") Predicate access);

    /**
     * 读取授权范围内单条核算组记录。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = "read")
    @Select("SELECT " + GROUP_COLUMNS + " FROM md_accounting_group g"
            + " WHERE g.tenant_id = #{__verifiedTenant} AND g.id = UUID_TO_BIN(#{id}) /*appnexus-bind:access*/")
    Map<String, Object> findVisible(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id,
                                    @Param("access") Predicate access);

    /**
     * 读取单个核算组的关联部门原记录；按父核算组行范围谓词校验可见性。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = {"read", "assign_department"})
    @Select("SELECT BIN_TO_UUID(d.id) id, BIN_TO_UUID(d.department_id) departmentId, d.is_default isDefault"
            + " FROM md_accounting_group_department d"
            + " JOIN md_accounting_group g ON g.tenant_id = d.tenant_id AND g.id = d.accounting_group_id"
            + " WHERE d.tenant_id = #{__verifiedTenant} AND d.accounting_group_id = UUID_TO_BIN(#{id})"
            + " /*appnexus-bind:access*/ ORDER BY d.is_default DESC, d.created_at")
    List<Map<String, Object>> listDepartments(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id,
                                              @Param("access") Predicate access);

    /**
     * 分页查询单据可选的启用核算组；若传入 departmentId 则限定已关联部门，默认项排最前。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = "read")
    @Select({"<script>",
        "SELECT ", GROUP_COLUMNS, ",",
        "<choose>",
        "  <when test='departmentId != null'>",
        "    TRUE departmentLinked, d.is_default departmentDefault",
        "    FROM md_accounting_group g",
        "    JOIN md_accounting_group_department d ON d.tenant_id = g.tenant_id",
        "      AND d.accounting_group_id = g.id AND d.department_id = UUID_TO_BIN(#{departmentId})",
        "  </when>",
        "  <otherwise>",
        "    FALSE departmentLinked, FALSE departmentDefault",
        "    FROM md_accounting_group g",
        "  </otherwise>",
        "</choose>",
        " WHERE g.tenant_id = #{__verifiedTenant} AND g.enabled = TRUE",
        "<if test='keyword != null'> AND (LOWER(g.code) LIKE CONCAT('%', LOWER(#{keyword}), '%') OR LOWER(g.name) LIKE CONCAT('%', LOWER(#{keyword}), '%'))</if>",
        " /*appnexus-bind:access*/",
        " ORDER BY departmentDefault DESC, g.depth, g.code LIMIT #{size} OFFSET #{offset}",
        "</script>"})
    List<Map<String, Object>> querySelectable(@Param("__verifiedTenant") byte[] tenant,
                                              @Param("keyword") String keyword,
                                              @Param("departmentId") String departmentId,
                                              @Param("offset") int offset,
                                              @Param("size") int size,
                                              @Param("access") Predicate access);

    /**
     * 统计可用核算组数量。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = "read")
    @Select({"<script>",
        "SELECT COUNT(*) FROM md_accounting_group g",
        "<if test='departmentId != null'>",
        " JOIN md_accounting_group_department d ON d.tenant_id = g.tenant_id",
        "   AND d.accounting_group_id = g.id AND d.department_id = UUID_TO_BIN(#{departmentId})",
        "</if>",
        " WHERE g.tenant_id = #{__verifiedTenant} AND g.enabled = TRUE",
        "<if test='keyword != null'> AND (LOWER(g.code) LIKE CONCAT('%', LOWER(#{keyword}), '%') OR LOWER(g.name) LIKE CONCAT('%', LOWER(#{keyword}), '%'))</if>",
        " /*appnexus-bind:access*/",
        "</script>"})
    long countSelectable(@Param("__verifiedTenant") byte[] tenant,
                         @Param("keyword") String keyword,
                         @Param("departmentId") String departmentId,
                         @Param("access") Predicate access);

    /**
     * 查询某部门当前唯一启用的默认核算组。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = "read")
    @Select("SELECT " + GROUP_COLUMNS + " FROM md_accounting_group g"
            + " JOIN md_accounting_group_department d ON d.tenant_id = g.tenant_id"
            + " AND d.accounting_group_id = g.id AND d.department_id = UUID_TO_BIN(#{departmentId}) AND d.is_default = TRUE"
            + " WHERE g.tenant_id = #{__verifiedTenant} AND g.enabled = TRUE /*appnexus-bind:access*/ LIMIT 1")
    Map<String, Object> findDefaultForDepartment(@Param("__verifiedTenant") byte[] tenant,
                                                 @Param("departmentId") String departmentId,
                                                 @Param("access") Predicate access);

    /**
     * 统计指定集合中启用、授权可见且（若 departmentId 非空）已关联部门的数量。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup", actions = "read")
    @Select({"<script>",
        "SELECT COUNT(DISTINCT g.id) FROM md_accounting_group g",
        "<if test='departmentId != null'>",
        " JOIN md_accounting_group_department d ON d.tenant_id = g.tenant_id",
        "   AND d.accounting_group_id = g.id AND d.department_id = UUID_TO_BIN(#{departmentId})",
        "</if>",
        " WHERE g.tenant_id = #{__verifiedTenant} AND g.enabled = TRUE",
        " AND g.id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>UUID_TO_BIN(#{id})</foreach>",
        " /*appnexus-bind:access*/",
        "</script>"})
    long countSelectableByIds(@Param("__verifiedTenant") byte[] tenant,
                              @Param("ids") List<String> ids,
                              @Param("departmentId") String departmentId,
                              @Param("access") Predicate access);

    /**
     * 同写事务锁定本租户核算组树拓扑元数据，仅内部写用例校验层级、成环及启用子类使用。
     */
    @GuardedScope(tenant = "__verifiedTenant", serviceOperation = "masterdata.accountinggroup:tree-lock", serviceKeys = {"tenantKey"})
    @Select("SELECT BIN_TO_UUID(id) id, BIN_TO_UUID(parent_id) parentId, depth, enabled, name, version"
            + " FROM md_accounting_group WHERE tenant_id = #{__verifiedTenant} AND CHAR_LENGTH(#{tenantKey}) = 36 ORDER BY id FOR UPDATE")
    List<Map<String, Object>> lockTreeMeta(@Param("__verifiedTenant") byte[] tenant, @Param("tenantKey") String tenantKey);

    /**
     * 按操作权限范围锁定目标核算组记录。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup",
            actions = {"update", "set_status", "assign_department"})
    @Select("SELECT " + GROUP_COLUMNS + " FROM md_accounting_group g"
            + " WHERE g.tenant_id = #{__verifiedTenant} AND g.id = UUID_TO_BIN(#{id}) /*appnexus-bind:access*/ FOR UPDATE")
    Map<String, Object> lockTarget(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id,
                                   @Param("access") Predicate access);

    /**
     * 校验写入或变更所属组织后的记录仍落在当前写入许可范围内。
     */
    @GuardedScope(tenant = "__verifiedTenant", predicate = "access", resource = "masterdata.accountinggroup",
            actions = {"create", "update"})
    @Select("SELECT BIN_TO_UUID(g.id) id FROM md_accounting_group g"
            + " WHERE g.tenant_id = #{__verifiedTenant} AND g.id = UUID_TO_BIN(#{id}) /*appnexus-bind:access*/")
    String verifyScope(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id, @Param("access") Predicate access);

    /**
     * 新增核算组。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "id", resource = "masterdata.accountinggroup",
            actions = "create", target = "organizationId")
    @Insert("INSERT INTO md_accounting_group(id, tenant_id, parent_id, depth, code, name, organization_id,"
            + " remarks, enabled, version, created_by, updated_by)"
            + " VALUES(UUID_TO_BIN(#{id}), #{__verifiedTenant}, UUID_TO_BIN(#{parentId}), #{depth},"
            + " #{code}, #{name}, UUID_TO_BIN(#{organizationId}), #{remarks}, TRUE, 0,"
            + " UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))")
    int insertGroup(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id, @Param("parentId") String parentId,
                    @Param("depth") int depth, @Param("code") String code, @Param("name") String name,
                    @Param("organizationId") String organizationId, @Param("remarks") String remarks,
                    @Param("actor") String actor);

    /**
     * 更新核算组基本信息或上级节点（乐观锁 CAS）。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "id", resource = "masterdata.accountinggroup", actions = "update")
    @Update("UPDATE md_accounting_group SET parent_id = UUID_TO_BIN(#{parentId}), depth = #{depth},"
            + " name = #{name}, organization_id = UUID_TO_BIN(#{organizationId}), remarks = #{remarks},"
            + " version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = #{__verifiedTenant} AND id = UUID_TO_BIN(#{id}) AND version = #{version}")
    int updateGroup(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id, @Param("parentId") String parentId,
                    @Param("depth") int depth, @Param("name") String name,
                    @Param("organizationId") String organizationId, @Param("remarks") String remarks,
                    @Param("version") long version, @Param("actor") String actor);

    /**
     * 移动子树后同步更新单个后代节点的深度，绑定父节点 update 写许可。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "rootId", resource = "masterdata.accountinggroup", actions = "update")
    @Update("UPDATE md_accounting_group SET depth = #{depth}, updated_by = UUID_TO_BIN(#{actor}),"
            + " updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = #{__verifiedTenant} AND id = UUID_TO_BIN(#{nodeId})")
    int updateNodeDepth(@Param("__verifiedTenant") byte[] tenant, @Param("rootId") String rootId,
                        @Param("nodeId") String nodeId, @Param("depth") int depth, @Param("actor") String actor);

    /**
     * 启停核算组（乐观锁及状态变化检查）。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "id", resource = "masterdata.accountinggroup", actions = "set_status")
    @Update("UPDATE md_accounting_group SET enabled = #{enabled}, version = version + 1,"
            + " updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = #{__verifiedTenant} AND id = UUID_TO_BIN(#{id})"
            + " AND version = #{version} AND enabled <> #{enabled}")
    int updateStatus(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id,
                     @Param("enabled") boolean enabled, @Param("version") long version, @Param("actor") String actor);

    /**
     * 仅删除当前操作者组织范围内受管理的部门关系，未纳入列表的范围外关系保持不动。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "id", resource = "masterdata.accountinggroup", actions = "assign_department")
    @Delete({"<script>",
        "DELETE FROM md_accounting_group_department WHERE tenant_id = #{__verifiedTenant}",
        " AND accounting_group_id = UUID_TO_BIN(#{id})",
        " AND department_id IN <foreach collection='deptIds' item='deptId' open='(' separator=',' close=')'>UUID_TO_BIN(#{deptId})</foreach>",
        "</script>"})
    int deleteDepartmentsByIds(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id,
                               @Param("deptIds") List<String> deptIds);

    /**
     * 若新设为默认，先清除同一部门上其他核算组的默认标记，保证 uk_md_acct_group_dept_default 唯一。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "id", resource = "masterdata.accountinggroup", actions = "assign_department")
    @Update("UPDATE md_accounting_group_department SET is_default = FALSE,"
            + " updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = #{__verifiedTenant} AND department_id = UUID_TO_BIN(#{deptId}) AND is_default = TRUE")
    int clearOtherDefault(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id,
                          @Param("deptId") String deptId, @Param("actor") String actor);

    /**
     * 写入核算组与部门关联。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "id", resource = "masterdata.accountinggroup", actions = "assign_department")
    @Insert("INSERT INTO md_accounting_group_department(id, tenant_id, accounting_group_id, department_id,"
            + " is_default, created_by, updated_by)"
            + " VALUES(UUID_TO_BIN(#{rowId}), #{__verifiedTenant}, UUID_TO_BIN(#{id}), UUID_TO_BIN(#{deptId}),"
            + " #{isDefault}, UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))")
    int insertDepartment(@Param("__verifiedTenant") byte[] tenant, @Param("rowId") String rowId,
                         @Param("id") String id, @Param("deptId") String deptId,
                         @Param("isDefault") boolean isDefault, @Param("actor") String actor);

    /**
     * 在部门关系发生变更时同步推进核算组乐观锁版本及修改审计。
     */
    @GuardedScope(tenant = "__verifiedTenant", recordId = "id", resource = "masterdata.accountinggroup", actions = "assign_department")
    @Update("UPDATE md_accounting_group SET version = version + 1, updated_by = UUID_TO_BIN(#{actor}),"
            + " updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = #{__verifiedTenant} AND id = UUID_TO_BIN(#{id}) AND version = #{version}")
    int touchVersion(@Param("__verifiedTenant") byte[] tenant, @Param("id") String id,
                     @Param("version") long version, @Param("actor") String actor);
}
