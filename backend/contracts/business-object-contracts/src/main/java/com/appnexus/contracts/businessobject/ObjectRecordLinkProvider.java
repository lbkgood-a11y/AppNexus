package com.appnexus.contracts.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.RecordLink;

/**
 * 业务对象跨对象受控协作链接（及可选异步预备事件）的可选扩展 SPI。
 * <p>仅显式开放手工/自动跨对象协作或原单补充属性授权的对象实现此接口。
 */
public interface ObjectRecordLinkProvider extends BusinessObjects.Provider {
  /**
   * 返回本对象固定的跨对象协作端口；若同时支持异步预备事件，可返回 {@link BusinessObjects.PreparationLink}。
   *
   * @return 跨对象协作执行端口；未启用协作时允许返回 null
   */
  RecordLink recordLink();
}
