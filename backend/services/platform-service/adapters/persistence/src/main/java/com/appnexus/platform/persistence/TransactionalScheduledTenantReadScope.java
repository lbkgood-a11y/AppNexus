package com.appnexus.platform.persistence;

import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.platform.tenant.ScheduledTenantReadScope;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;

/** 在已声明的进程内调度调用中复核委托成员，只对显式声明的语句提供同事务租户绑定。 */
@Component
public final class TransactionalScheduledTenantReadScope implements ScheduledTenantReadScope {
    private static final Object RESOURCE = new Object();
    private final ScheduledOperations scheduled;
    private final TenantAccess memberships;

    /** @param scheduled 统一进程内系统操作准入 @param memberships 当前租户成员权威来源 */
    public TransactionalScheduledTenantReadScope(ScheduledOperations scheduled, TenantAccess memberships) {
        this.scheduled = scheduled;
        this.memberships = memberships;
    }

    @Override
    public <T> T read(String operation, String authority, UUID tenantId, UUID accountId,
                      Function<VerifiedTenantContext,T> work) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || RequestContextHolder.getRequestAttributes() != null
                || TransactionSynchronizationManager.hasResource(RESOURCE)
                || operation == null || operation.isBlank() || authority == null || !authority.startsWith("system.")
                || tenantId == null || accountId == null) {
            throw new SecurityException("SCHEDULED_TENANT_READ_SCOPE_REQUIRED");
        }
        scheduled.require(operation, authority);
        var member = memberships.available(accountId).stream()
            .filter(value -> tenantId.equals(value.tenantId())).findFirst()
            .orElseThrow(() -> new SecurityException("SCHEDULED_TENANT_MEMBERSHIP_REQUIRED"));
        // 版本只用于进程内上下文，不代表 HTTP 会话版本。定时读取不绑定请求人员身份。
        var context = new VerifiedTenantContext(accountId, tenantId, member.memberId(), 1L);
        var scope = new Binding(authority, context);
        TransactionSynchronizationManager.bindResource(RESOURCE, scope);
        try {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void suspend() {
                    clear(scope);
                }

                @Override public void resume() {
                    if (scope.active) TransactionSynchronizationManager.bindResource(RESOURCE, scope);
                }

                @Override public void afterCompletion(int status) {
                    scope.active = false;
                    clear(scope);
                }
            });
            return work.apply(context);
        } finally {
            // 即便调用者捕获异常并继续原事务，接下来的语句也不能复用此读取上下文。
            scope.active = false;
            clear(scope);
        }
    }

    /** 只对当前事务中仍然有效且声明匹配的只读语句返回上下文。 */
    static VerifiedTenantContext current(String authority) {
        var scope = currentBinding();
        return scope != null && authority.equals(scope.authority) ? scope.context : null;
    }

    /** @return 当前后台授权分支的可信主体，用于复核已经绑定的行权限计划 */
    static VerifiedTenantContext currentSubject() {
        var scope = currentBinding();
        return scope == null ? null : scope.context;
    }

    /** @return 不可跨回调复用的本次读取作用域标识 */
    static Object currentToken() {
        return currentBinding();
    }

    private static Binding currentBinding() {
        var resource = TransactionSynchronizationManager.getResource(RESOURCE);
        return resource instanceof Binding scope && scope.active
                && TransactionSynchronizationManager.isActualTransactionActive()
                && RequestContextHolder.getRequestAttributes() == null ? scope : null;
    }

    private static void clear(Binding scope) {
        if (TransactionSynchronizationManager.getResource(RESOURCE) == scope) {
            TransactionSynchronizationManager.unbindResource(RESOURCE);
        }
    }

    private static final class Binding {
        private final String authority;
        private final VerifiedTenantContext context;
        private boolean active = true;

        private Binding(String authority, VerifiedTenantContext context) {
            this.authority = authority;
            this.context = context;
        }
    }
}
