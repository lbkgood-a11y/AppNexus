package com.appnexus.masterdata.adapter.persistence.masterdata;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 仓库归属范围事实查询 Mapper；仅供运行态动态参数 CURRENT_WAREHOUSE 解析使用，
 * 仅返回当前租户内归属于指定组织集合的启用仓库 UUID，不暴露其他业务字段。
 */
@Mapper
@PlatformScoped(tables = {"md_warehouse"})
public interface SubjectScopeWarehouseMapper {
    /**
     * 按可信租户及组织集合读取启用仓库 UUID。
     * @param tenant 可信租户 UUID
     * @param organizations 已展开的组织 UUID 列表（1–500 个）
     * @return 启用仓库 UUID 字符串列表
     */
    @GuardedScope(tenant = "tenant", serviceOperation = "access.scope:warehouses", serviceKeys = {"tenant"}, serviceRead = true)
    @Select({
        "<script>",
        "SELECT BIN_TO_UUID(id) FROM md_warehouse WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND enabled=TRUE AND organization_id IN",
        "<foreach collection='organizations' item='org' open='(' separator=',' close=')'>UUID_TO_BIN(#{org})</foreach>",
        "ORDER BY id",
        "</script>"
    })
    List<String> enabledWarehousesByOrganizations(@Param("tenant") String tenant, @Param("organizations") List<String> organizations);
}
