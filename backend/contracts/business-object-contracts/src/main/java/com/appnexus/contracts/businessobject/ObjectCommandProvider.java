package com.appnexus.contracts.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.Operation;
import java.util.Set;

/**
 * 业务对象类型化直达命令的可选扩展 SPI。
 * <p>仅对通过公共对象命令入口（{@code /api/business-object-executions} 或平台命令入口）
 * 暴露直达命令的对象实现此接口，专用 REST 控制器对象无需实现。
 */
public interface ObjectCommandProvider extends BusinessObjects.Provider {
  /**
   * 对象明确开放的类型化命令操作编码集合。
   *
   * @return 已接通命令运行时的操作编码集合
   */
  Set<String> commandOperations();

  /**
   * 租户命令的既有功能准入权限集合；多个权限码取任一通过，平台命令只能声明单一权限。
   *
   * @param operation 同一提供者声明且已接通的命令操作
   * @return 许可的功能权限编码集合，缺省沿用操作主权限码
   */
  default Set<String> commandPermissions(Operation operation) {
    return Set.of(operation.permissionCode());
  }

  /**
   * 对象唯一命令运行端口；装配时校验其输入类型映射必须覆盖全部 {@link #commandOperations()}。
   *
   * @return 命令执行运行时端口；当前环境未装配时允许返回 null
   */
  BusinessObjectCommandRuntime commandRuntime();
}
