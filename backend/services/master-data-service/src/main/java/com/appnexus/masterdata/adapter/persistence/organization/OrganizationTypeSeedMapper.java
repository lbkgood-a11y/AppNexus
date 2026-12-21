package com.appnexus.masterdata.adapter.persistence.organization;

import com.appnexus.persistence.mybatis.PlatformScoped;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 组织类型初始化写入；只在租户开通事务中补齐缺失的标准类型编码。
 * 不修改租户已有类型，也不覆盖租户自定义的名称与启停状态。
 */
@Mapper
@PlatformScoped(tables = {"tenant_organization_type"})
public interface OrganizationTypeSeedMapper {
    /**
     * 按编码补齐缺失的组织类型。
     *
     * @param tenant 可信租户 UUID
     * @param code 类型编码，创建后不可改，是业务识别依据
     * @param name 类型名称
     * @return 新增时为 1，类型已存在时为 0
     */
    @com.appnexus.persistence.mybatis.GuardedScope(tenant = "tenant",
            serviceOperation = "organization.type:seed", serviceKeys = {"tenant"})
    @Insert("INSERT INTO tenant_organization_type(tenant_id,id,code,name) "
            + "SELECT UUID_TO_BIN(#{tenant}),UUID_TO_BIN(UUID()),#{code},#{name} "
            + "WHERE NOT EXISTS(SELECT 1 FROM tenant_organization_type WHERE tenant_id=UUID_TO_BIN(#{tenant}) AND (code=#{code} OR name=#{name}))")
    int seedType(@Param("tenant") String tenant, @Param("code") String code, @Param("name") String name);
}
