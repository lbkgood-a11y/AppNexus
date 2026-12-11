package com.appnexus.platform.tenant;

import java.util.UUID;
import java.util.function.Function;

/** 宿主进程内定时读取端口，仅供已接通固定系统操作的执行适配器调用。 */
public interface ScheduledTenantReadScope {
    /**
     * 复核系统操作和受委托账号的当前租户成员关系，在当前写事务内开放显式允许的只读语句。
     *
     * @param operation 由执行适配器在代码中固定的系统操作标识
     * @param authority 对应系统权限编码，禁止从计划参数或 HTTP 请求提供
     * @param tenantId 从可信计划及执行记录取得的租户
     * @param accountId 服务端记录的授权委托账号，不是机器审计账号
     * @param work 使用已复核租户身份的读取工作；禁止传播到异步线程
     * @param <T> 结果类型
     * @return 实际读取结果
     * @throws SecurityException 操作、成员或当前事务边界无效
     */
    <T> T read(String operation, String authority, UUID tenantId, UUID accountId, Function<VerifiedTenantContext,T> work);
}
