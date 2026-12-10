package com.appnexus.platform.persistence.businessobject.configuration;

import com.appnexus.platform.businessobject.port.ConfigurationTransaction;
import java.util.function.Supplier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Spring 事务适配；复用原 REQUIRED 传播，保证嵌套管控与追加审计原子提交。 */
public final class SpringConfigurationTransaction implements ConfigurationTransaction {
  private final TransactionTemplate transaction;
  private final TransactionTemplate independent;

  /** @param manager 与 ConfigurationStore 同数据源的事务管理器，禁止每个写操作独立连接 */
  public SpringConfigurationTransaction(PlatformTransactionManager manager) {
    transaction = new TransactionTemplate(manager);
    independent=new TransactionTemplate(manager);
    independent.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** {@inheritDoc} */
  @Override public void run(Runnable work) {
    transaction.executeWithoutResult(status -> work.run());
  }

  /** {@inheritDoc} */
  @Override public <T> T call(Supplier<T> work) {
    return transaction.execute(status -> work.get());
  }

  /** {@inheritDoc} */
  @Override public void afterRollback(Runnable work){
    org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
        new org.springframework.transaction.support.TransactionSynchronization(){
          @Override public void afterCompletion(int status){
            if(status==STATUS_ROLLED_BACK)independent.executeWithoutResult(ignored->work.run());
          }
        });
  }

  /** 由 Spring 事务同步器持有，不使用可继承线程变量，不跨新事务。 */
  private static final class Correlation implements org.springframework.transaction.support.TransactionSynchronization {
    final Trace value;
    boolean active=true;
    Correlation(Trace value){this.value=value;}
  }

  /** {@inheritDoc} */
  @Override public Trace trace(){
    if(!org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive())return null;
    var syncs=org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations();
    for(var sync:syncs.reversed())if(sync instanceof Correlation item&&item.active)return item.value;
    return null;
  }

  /** {@inheritDoc} */
  @Override public <T> T traced(Trace trace,Supplier<T> work){
    var item=new Correlation(trace);
    org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(item);
    try{return work.get();}finally{item.active=false;}
  }
}
