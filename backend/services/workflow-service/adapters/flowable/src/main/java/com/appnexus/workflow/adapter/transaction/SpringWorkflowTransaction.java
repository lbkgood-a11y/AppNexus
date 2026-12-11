package com.appnexus.workflow.adapter.transaction;

import com.appnexus.contracts.workflow.WorkflowRejection;
import com.appnexus.workflow.application.WorkflowTransaction;
import java.sql.SQLException;
import java.util.function.Supplier;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 工作流同数据源 REQUIRED 事务适配，在回滚后转换已识别的数据库写冲突。 */
public final class SpringWorkflowTransaction implements WorkflowTransaction {
    private final TransactionTemplate transaction;

    /** @param manager 工作流与业务写入共用的事务管理器 */
    public SpringWorkflowTransaction(PlatformTransactionManager manager) {
        transaction = new TransactionTemplate(manager);
    }

    /**
     * 执行一次事务并保持原失败回滚，不在服务端重放外部副作用。
     * @param work 当前事务的业务操作
     * @return 业务结果
     * @throws WorkflowRejection MySQL 死锁或锁等待超时
     */
    @Override
    public <T> T required(Supplier<T> work) {
        try {
            return transaction.execute(status -> work.get());
        } catch (RuntimeException failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof PessimisticLockingFailureException
                        || cause instanceof SQLException sql && (sql.getErrorCode() == 1213 || sql.getErrorCode() == 1205)) {
                    var conflict = new WorkflowRejection("WORKFLOW_WRITE_CONFLICT", 409);
                    conflict.initCause(failure);
                    throw conflict;
                }
            }
            throw failure;
        }
    }
}
