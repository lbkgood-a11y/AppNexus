package com.appnexus.workflow.adapter.flowable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.workflow.api.WorkflowManagement;
import com.appnexus.workflow.application.WorkflowRuntime;

import com.appnexus.workflow.core.port.WorkflowEngine;
import org.flowable.engine.ProcessEngine;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class WorkflowEngineConfigurationTest {
  @Test
  void defaultDoesNotRequireDatabaseOrStartEngine() {
    new ApplicationContextRunner()
        .withUserConfiguration(WorkflowEngineConfiguration.class)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).doesNotHaveBean(ProcessEngine.class);
              assertThat(context).doesNotHaveBean(WorkflowEngine.class);
            });
  }

  @Test
  void enablingWithoutInfrastructureFailsClosed() {
    new ApplicationContextRunner()
        .withUserConfiguration(WorkflowEngineConfiguration.class)
        .withPropertyValues("app.workflow.engine.enabled=true")
        .run(context -> assertThat(context).hasFailed());
  }

  /** 调度声明拒绝时，Worker 不得进入维护或领取逻辑。 */
  @Test
  void workerChecksAuthorizationBeforeTouchingJobs() {
    var runtime = mock(WorkflowRuntime.class);
    var authorization = mock(ScheduledOperations.class);
    var worker = new WorkflowWorker(runtime,authorization);
    var order = inOrder(authorization,runtime);
    worker.run();
    order.verify(authorization).require(WorkflowManagement.PROCESS_JOBS,WorkflowManagement.JOB_WORKER_AUTHORITY);
    order.verify(runtime).maintain();
    order.verify(runtime).dispatch();
    clearInvocations(runtime);
    doThrow(new SecurityException("denied")).when(authorization)
        .require(WorkflowManagement.PROCESS_JOBS,WorkflowManagement.JOB_WORKER_AUTHORITY);
    assertThatThrownBy(worker::run).isInstanceOf(SecurityException.class);
    verifyNoInteractions(runtime);
  }

  /** MySQL 锁冲突经事务回滚后转为稳定拒绝，业务动作只执行一次。 */
  @Test
  void lockConflictIsClassifiedAfterRollbackWithoutReplay() {
    for (int errorCode : new int[]{1205, 1213}) {
      var manager = mock(org.springframework.transaction.PlatformTransactionManager.class);
      var status = new org.springframework.transaction.support.SimpleTransactionStatus();
      when(manager.getTransaction(any())).thenReturn(status);
      var transaction = new com.appnexus.workflow.adapter.transaction.SpringWorkflowTransaction(manager);
      var failure = new IllegalStateException(new java.sql.SQLException("数据库内部信息", "40001", errorCode));
      var calls = new java.util.concurrent.atomic.AtomicInteger();
      assertThatThrownBy(() -> transaction.required(() -> {
        calls.incrementAndGet();
        throw failure;
      })).isInstanceOfSatisfying(com.appnexus.contracts.workflow.WorkflowRejection.class, rejected -> {
        assertThat(rejected.code()).isEqualTo("WORKFLOW_WRITE_CONFLICT");
        assertThat(rejected.status()).isEqualTo(409);
        assertThat(rejected.getCause()).isSameAs(failure);
      });
      assertThat(calls.get()).isEqualTo(1);
      verify(manager).rollback(status);
      verify(manager, never()).commit(any());
    }
  }
}
