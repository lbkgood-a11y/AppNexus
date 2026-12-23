package com.appnexus.contracts.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.CreationPort;

/**
 * 业务对象同步创建与并行操作编排的可选扩展 SPI。
 * <p>仅开放受控同步建单或跨对象并行编排的对象实现此接口，纯目录及独立业务对象无需实现。
 */
public interface ObjectCreationProvider extends BusinessObjects.Provider {
  /**
   * 返回本对象的受控创建与并行操作执行端口。
   *
   * @return 创建执行端口；当前环境未装配时允许返回 null
   */
  CreationPort creationPort();
}
