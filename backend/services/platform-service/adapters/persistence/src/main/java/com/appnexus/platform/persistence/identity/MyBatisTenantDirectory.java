package com.appnexus.platform.persistence.identity;

import com.appnexus.platform.tenant.TenantDirectory;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** 租户存在性适配；固定平台租户表查询，调用方必须先校验平台管理权限。类保留可代理，以支持宿主持久化异常转换。 */
@Repository
public class MyBatisTenantDirectory implements TenantDirectory {
  private final TenantAccessMapper mapper;
  private final org.springframework.beans.factory.ObjectProvider<com.appnexus.platform.authorization.ScopedWriteGate> gate;
  private final org.springframework.beans.factory.ObjectProvider<com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations> scheduled;
  /**
   * @param mapper 固定租户表查询
   * @param gate 当前事务技术访问门禁
   * @param scheduled 延迟校验已装配的专属机器操作，避免把目录存在性当作出站授权
   */
  public MyBatisTenantDirectory(TenantAccessMapper mapper,
      org.springframework.beans.factory.ObjectProvider<com.appnexus.platform.authorization.ScopedWriteGate> gate,
      org.springframework.beans.factory.ObjectProvider<com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations> scheduled){
    this.mapper=mapper;this.gate=gate;this.scheduled=scheduled;
  }
  /** {@inheritDoc} */
  @org.springframework.transaction.annotation.Transactional(readOnly=true,propagation=org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
  @Override public boolean enabled(UUID tenant){
    // 每次签名前在独立短事务读取最新租户开关，不复用消费事务的旧快照。
    gate.getObject().authorizeServiceRead(tenant,com.appnexus.platform.tenant.TaskManagement.RECEIPT_AUTHORITY,
        java.util.List.of(tenant.toString()),()->{
          scheduled.getObject().require(com.appnexus.platform.tenant.TaskManagement.DELIVER_RECEIPT,
              com.appnexus.platform.tenant.TaskManagement.RECEIPT_AUTHORITY);
          return !tenant.equals(new UUID(0,0));
        });
    return mapper.enabled(tenant.toString());
  }
  /** {@inheritDoc} */
  @Override public boolean exists(UUID tenant){return mapper.exists(tenant.toString());}
}
