package com.appnexus.platform.businessobject.port;

import java.util.function.Supplier;

/** 对象配置用例事务端口；嵌套调用加入当前事务，异常必须回滚配置、解析与审计。 */
public interface ConfigurationTransaction {
  /**
   * 在 REQUIRED 语义事务中执行写用例，禁止单条 SQL 独立提交。
   * @param work 已完成上下文建立的业务回调；异常向上传播并回滚
   */
  void run(Runnable work);

  /**
   * 在 REQUIRED 语义事务中执行有返回值的用例。
   * @param <T> 不依赖存储技术的业务结果类型
   * @param work 业务回调，必须与配置存储共享连接和事务管理器
   * @return 回调结果；不吞掉业务异常
   */
  <T> T call(Supplier<T> work);

  /** 注册原事务回滚后的独立审计写入；无事务适配时拒绝启用，不能提前提交业务结果。 */
  default void afterRollback(Runnable work){throw new IllegalStateException("BUSINESS_OBJECT_TRANSACTION_REQUIRED");}

  /** 编排上下文仅含链路和父投递键，禁止携带认证信息或复制到后台线程。 */
  record Trace(String trace,String event,boolean undo){}
  /** @return 当前事务内正在执行的编排节点，普通请求返回空 */
  default Trace trace(){return null;}
  /** 在事务内向下游传递关联键，不延长到下一次调用。 */
  default <T> T traced(Trace trace,Supplier<T> work){throw new IllegalStateException("BUSINESS_OBJECT_TRANSACTION_REQUIRED");}
}
