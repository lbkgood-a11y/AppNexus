package com.appnexus.platform.persistence.capability;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.contracts.workflow.WorkflowPlatform.Option;
import java.util.List;
import org.apache.ibatis.annotations.*;
/** 已准入流程/打印公开桥接的最小目录固定SQL；后台及机器身份由原公共契约校验，不伪造租户请求。 */
@Mapper
@PlatformScoped(tables={"tenant_member","identity_account","platform_tenant","business_object_configuration"})
public interface CapabilityDirectoryMapper {
 /** 锁定命中的同租户引用，不投影其他管理域的对象名、条件或单据数据。 */
 @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="workflow:publish",serviceKeys={"definition"},serviceRead=true)
 @Select("""
   SELECT 1 FROM business_object_configuration WHERE tenant_id=#{tenant}
   AND (JSON_CONTAINS(draft,JSON_OBJECT('service','WORKFLOW','definitionId',#{definition}))
     OR JSON_CONTAINS(published,JSON_OBJECT('service','WORKFLOW','definitionId',#{definition})))
   LIMIT 1 FOR UPDATE
   """)
 Integer workflowReference(@Param("tenant") String tenant,@Param("definition") String definition);
 /** 相同场景编码在租户间独立，草稿与当前发布版本均阻止破坏性更新。 */
 @com.appnexus.persistence.mybatis.GuardedScope(tenant="tenant",serviceOperation="print.template:publish",serviceKeys={"scene"},serviceRead=true)
 @Select("""
   SELECT 1 FROM business_object_configuration WHERE tenant_id=#{tenant}
   AND (JSON_CONTAINS(draft,JSON_OBJECT('service','PRINT','sceneCode',#{scene}))
     OR JSON_CONTAINS(published,JSON_OBJECT('service','PRINT','sceneCode',#{scene})))
   LIMIT 1 FOR UPDATE
   """)
 Integer printReference(@Param("tenant") String tenant,@Param("scene") String scene);
 /** @param actor 可信实际账号UUID @return 当前启用状态；不存在返回null并拒绝 */
 @Select("SELECT enabled FROM identity_account WHERE id=UUID_TO_BIN(#{actor})")
 Boolean activeAccount(@Param("actor") String actor);
 /** @param tenant 可信租户UUID @return 启用成员最小姓名目录，不授予人员档案读取权 */
 @Select("SELECT BIN_TO_UUID(a.id) id,a.display_name name FROM tenant_member m JOIN identity_account a ON a.id=m.account_id WHERE m.tenant_id=UUID_TO_BIN(#{tenant}) AND m.enabled=TRUE AND m.removed_at IS NULL AND a.enabled=TRUE ORDER BY a.display_name,a.id")
 List<Option> members(@Param("tenant") String tenant);
 /** @param tenant 打印平台已验证的机器身份绑定租户UUID @return 租户显示名称，不含成员或业务数据 */
 @Select("SELECT name FROM platform_tenant WHERE id=UUID_TO_BIN(#{tenant})")
 String tenantName(@Param("tenant") String tenant);
}
