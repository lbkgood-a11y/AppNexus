package com.appnexus.platform.persistence;
import com.appnexus.error.AppException;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.persistence.mybatis.*;
import java.sql.Connection;
import java.util.*;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.*;
import com.appnexus.platform.persistence.platformscope.DeclarationReferenceMapper;

/**
 * 单表 SQL 执行门禁：仅允许租户 Mapper 中显式声明的固定语句形状。
 * 不尝试用正则改写任意 SQL；联表、子查询、批处理、动态 SQL 及租户列更新默认拒绝。
 * HTTP 请求属性由安全过滤器建立。后台只读聚合须由语句显式声明并绑定到调度事务。
 */
@Component
@Intercepts({
 @Signature(type=StatementHandler.class,method="prepare",args={Connection.class,Integer.class}),
 @Signature(type=org.apache.ibatis.executor.Executor.class,method="update",args={org.apache.ibatis.mapping.MappedStatement.class,Object.class}),
 @Signature(type=org.apache.ibatis.executor.Executor.class,method="query",args={org.apache.ibatis.mapping.MappedStatement.class,Object.class,org.apache.ibatis.session.RowBounds.class,org.apache.ibatis.session.ResultHandler.class})
})
public final class TenantSqlInterceptor implements Interceptor {
    /** 固定声明或 SQL 绑定的内部诊断原因；不得用于判断调用者是否有权限。 */
    private enum ScopeFailure {
        UNSUPPORTED_EXECUTOR,
        EXPLICIT_BATCH_FLUSH,
        AGGREGATE_STATEMENT_OUTSIDE_ALLOWLIST,
        INVALID_AGGREGATE_TABLE_ALLOWLIST,
        AGGREGATE_SQL_PARSE_FAILED,
        AGGREGATE_TABLE_OUTSIDE_ALLOWLIST,
        AGGREGATE_TENANT_BINDING_MISSING,
        PLATFORM_ALLOWLIST_MISSING,
        PLATFORM_SQL_PARSE_FAILED,
        PLATFORM_TABLE_OUTSIDE_ALLOWLIST,
        DECLARATION_SCAN_REQUIRES_STARTUP_TRANSACTION,
        SCOPE_DECLARATION_MISSING,
        INVALID_TENANT_TABLE_DECLARATION,
        UNSUPPORTED_TENANT_SQL_SHAPE,
        TENANT_BINDING_MISSING,
        INVALID_READ_FALLBACK_DECLARATION,
        PREDICATE_PLAN_MISSING,
        PREDICATE_RESOURCE_MISMATCH,
        READ_FALLBACK_PERMISSION_MISMATCH,
        PREDICATE_ACTION_MISMATCH,
        SERVICE_KEY_BINDING_MISSING,
        PREDICATE_SQL_FRAGMENT_MISSING,
        PREDICATE_PARAMETER_BINDING_MISSING,
        SCOPE_PLACEHOLDER_NOT_EXPANDED,
        INVALID_SERVICE_OPERATION_DECLARATION,
        SERVICE_TENANT_BINDING_MISSING,
        SERVICE_READ_REQUIRES_SELECT,
        INVALID_CATALOG_PUBLICATION_DECLARATION,
        INVALID_OPERATION_PERMISSIONS_DECLARATION,
        READ_FALLBACK_RECORD_BINDING_MISSING,
        CONFLICTING_PARENT_KEY_AND_TARGET
    }

    private static final AppException.Definition SCOPE_CONTRACT = new AppException.Definition(
        "PERSISTENCE_SCOPE_CONTRACT_VIOLATION", AppException.Kind.EXECUTION_CONTRACT, Map.of());

    private static final AppException.Definition SQL_PLAN_REQUIRED = new AppException.Definition(
        "SCOPED_SQL_PLAN_REQUIRED", AppException.Kind.EXECUTION_CONTRACT, Map.of());

    private final com.appnexus.platform.authorization.ScopedWriteGate scopedWrites;
    private final org.springframework.beans.factory.ObjectProvider<com.appnexus.platform.authorization.AccessAuthorization> authorization;
    private final org.springframework.beans.factory.ObjectProvider<com.appnexus.platform.audit.RecordAuditActor> auditActor;
    /** @param scopedWrites 与当前事务绑定的标准记录许可
     * @param authorization 平台查询权限执行器，延迟解析以避免持久化装配循环
     * @param auditActor 当前可信认证账号来源 */
    public TenantSqlInterceptor(com.appnexus.platform.authorization.ScopedWriteGate scopedWrites,
        org.springframework.beans.factory.ObjectProvider<com.appnexus.platform.authorization.AccessAuthorization> authorization,
        org.springframework.beans.factory.ObjectProvider<com.appnexus.platform.audit.RecordAuditActor> auditActor){
        this.scopedWrites=scopedWrites;
        this.authorization=authorization;
        this.auditActor=auditActor;
    }
    private void verifyScope(Class<?> mapper,String id,BoundSql sql,boolean select){
        String name=id.substring(id.lastIndexOf('.')+1);
        for (var method : mapper.getMethods()) {
            if (!method.getName().equals(name)) continue;
            for (var guard : method.getAnnotationsByType(GuardedScope.class)) {
                verifyGuard(guard,sql,select);
            }
        }
    }

    private void verifyGuard(GuardedScope guard,BoundSql sql,boolean select){
        var parameters=SystemMetaObject.forObject(sql.getParameterObject());
        if(!guard.when().isEmpty()&&!guard.whenValue().equals(String.valueOf(parameters.getValue(guard.when()))))return;
        if(guard.publishedErrorMessageRead()){
            String expected = """
                SELECT current_revision.text_zh zh,current_revision.text_en en
                FROM (
                    SELECT contract,text_zh,text_en FROM platform_error_message_revision
                    WHERE error_code=? ORDER BY version DESC LIMIT 1
                ) current_revision WHERE current_revision.contract=?
                """;
            var bindings=sql.getParameterMappings().stream().map(mapping->mapping.getProperty()).toList();
            if(!select || !sql.getSql().strip().replaceAll("\\s+"," ").equals(expected.strip().replaceAll("\\s+"," "))
                    || !bindings.equals(List.of("code","contract"))){
                throw new SecurityException("PUBLISHED_MESSAGE_SQL_INVALID");
            }
            return;
        }
        if(guard.writeOperationAuditAppend()){
            String expected = """
                INSERT INTO write_operation_audit(tenant_id,actor_id,operation_id,http_method,route_pattern,target_id,
                    request_key,trace_id,outcome,reason_code,response_status,response_time_ms,created_by,updated_by)
                SELECT UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,
                    ?,?,UUID_TO_BIN(?),?,
                    ?,?,?,?,UUID_TO_BIN(?),UUID_TO_BIN(?)
                WHERE NOT EXISTS(SELECT 1 FROM platform_administration_audit WHERE request_key=UUID_TO_BIN(?))
                  AND NOT EXISTS(SELECT 1 FROM tenant_parameter_audit WHERE request_key=UUID_TO_BIN(?))
                  AND NOT EXISTS(SELECT 1 FROM access_authorization_audit WHERE request_key=UUID_TO_BIN(?)
                      AND action IN ('ACCOUNT_ROLES_REPLACED','MEMBER_ROLES_REPLACED'))
                  AND NOT EXISTS(SELECT 1 FROM integration_call_audit WHERE request_key=UUID_TO_BIN(?))
                  AND NOT EXISTS(SELECT 1 FROM request_failure_audit WHERE request_key=UUID_TO_BIN(?))
                  AND NOT EXISTS(SELECT 1 FROM write_operation_audit WHERE request_key=UUID_TO_BIN(?))
                """;
            var expectedBindings = List.of(
                "tenant", "actor",
                "outcome.operation.operationId", "outcome.operation.httpMethod",
                "outcome.operation.routePattern", "outcome.operation.targetId",
                "outcome.requestKey", "outcome.traceId",
                "outcome.outcome", "outcome.reasonCode", "outcome.status", "outcome.elapsedMs",
                "actor", "actor",
                "outcome.requestKey", "outcome.requestKey", "outcome.requestKey",
                "outcome.requestKey", "outcome.requestKey", "outcome.requestKey"
            );
            var bindings = sql.getParameterMappings().stream().map(mapping -> mapping.getProperty()).toList();
            var current = com.appnexus.platform.audit.AuditRequestContext.current();
            Object rawOutcome = parameters.getValue("outcome");
            Object rawTenant = parameters.getValue("tenant");
            Object rawActor = parameters.getValue("actor");
            boolean validContext = current != null
                && rawOutcome instanceof com.appnexus.platform.audit.AuditRequestContext.WriteOutcome outcome
                && current.getRequestKey().equals(outcome.requestKey())
                && current.getTraceId().equals(outcome.traceId())
                && Objects.equals(rawActor, outcome.operation().actor().toString())
                && Objects.equals(rawTenant, outcome.operation().tenant() == null ? null : outcome.operation().tenant().toString());
            if (select || !validContext
                    || !sql.getSql().strip().replaceAll("\\s+", " ").equals(expected.strip().replaceAll("\\s+", " "))
                    || !bindings.equals(expectedBindings)) {
                throw new SecurityException("WRITE_OPERATION_AUDIT_SQL_INVALID");
            }
            return;
        }
        if(!guard.platformActor().isEmpty()){
            String path=guard.platformActor();
            var trustedActor = (guard.platformUpdate() || guard.platformInsert()) ? auditActor.getIfAvailable() : null;
            boolean writeAllowed=!select
                && ((guard.platformUpdate() && sql.getSql().stripLeading().toUpperCase(Locale.ROOT).startsWith("UPDATE "))
                    || (guard.platformInsert() && sql.getSql().stripLeading().toUpperCase(Locale.ROOT).startsWith("INSERT ")))
                && org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                && !org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                && trustedActor!=null
                && scopeTenant(parameters.getValue(path)).equals(trustedActor.accountId());
            if((!select&&!writeAllowed)||!guard.tenant().isEmpty()||guard.platformPermission().isEmpty()
                ||sql.getParameterMappings().stream().noneMatch(param->param.getProperty().equals(path)))
                throw new SecurityException("PLATFORM_SQL_PERMISSION_REQUIRED");
            var actor=scopeTenant(parameters.getValue(path));
            var subject=com.appnexus.platform.authorization.AccessAuthorization.Subject.platform(actor);
            if(!authorization.getObject().hasPermission(
                subject,guard.platformPermission()))
                throw new SecurityException("PLATFORM_SQL_PERMISSION_REQUIRED");
            if(!select && ((guard.platformInsert() && guard.platformWritePermissions().length==0)
                || (guard.platformWritePermissions().length>0 && Arrays.stream(guard.platformWritePermissions())
                    .noneMatch(permission->authorization.getObject().hasPermission(subject,permission)))))
                throw new SecurityException("PLATFORM_SQL_PERMISSION_REQUIRED");
            return;
        }
        if(!guard.ownerRead().isEmpty()){
            verifyOwnerRead(guard,sql,parameters,select);
            return;
        }
        String binding=guard.predicate();
        boolean readFallback=!guard.readFallback().isEmpty();
        if(readFallback){
            if(!select||!binding.isEmpty()||guard.recordId().isEmpty()||!guard.target().isEmpty()||guard.parentKey().length>0
                ||!guard.serviceOperation().isEmpty()||!guard.catalogPublication().isEmpty()||guard.operationPermissions().length>0)
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.INVALID_READ_FALLBACK_DECLARATION, null);
            if(parameters.getValue(guard.readFallback())!=null)binding=guard.readFallback();
        }
        if(!binding.isEmpty()){
            if(!(parameters.getValue(binding) instanceof com.appnexus.platform.authorization.RowAccessControl.Predicate predicate)
                ||predicate.plan()==null)
                throw AppException.contract(SQL_PLAN_REQUIRED, ScopeFailure.PREDICATE_PLAN_MISSING, null);
            var subject=predicate.plan().subject();
            // 跨主体或跨租户仍使用原拒绝，只有可信主体下的声明不匹配进入契约诊断。
            if(!sameScopeTenant(parameters.getValue(guard.tenant()),subject.tenantId()))
                throw new SecurityException("SCOPED_SQL_PLAN_REQUIRED");
            var attributes = RequestContextHolder.getRequestAttributes();
            var context = attributes instanceof ServletRequestAttributes request
                    && request.getRequest().getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext verified
                ? verified : TransactionalScheduledTenantReadScope.currentSubject();
            if(context != null && (!context.accountId().equals(subject.accountId())
                    || !context.memberId().equals(subject.memberId()) || !context.tenantId().equals(subject.tenantId())))
                throw new SecurityException("SCOPED_SQL_SUBJECT_MISMATCH");
            if(!guard.resource().equals(predicate.plan().resource()))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.PREDICATE_RESOURCE_MISMATCH, null);
            if(!sql.getSql().contains(ScopedSql.fragment(predicate.sql())))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.PREDICATE_SQL_FRAGMENT_MISSING, null);
            if(readFallback&&!predicate.plan().permissionCode().equals(guard.resource()+":read"))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.READ_FALLBACK_PERMISSION_MISMATCH, null);
            if(!readFallback&&guard.actions().length>0&&Arrays.stream(guard.actions()).noneMatch(action->
                predicate.plan().permissionCode().equals(guard.resource()+":"+action)))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.PREDICATE_ACTION_MISMATCH, null);
            for(int i=0;i<predicate.parameters().size();i++){
                String expected=binding+".parameters["+i+"]";
                if(sql.getParameterMappings().stream().noneMatch(parameter->parameter.getProperty().equals(expected)))
                    throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.PREDICATE_PARAMETER_BINDING_MISSING, null);
            }
        }else{
            var tenant=scopeTenant(parameters.getValue(guard.tenant()));
            if(!guard.serviceOperation().isEmpty()){
                if(guard.serviceKeys().length==0||guard.operationPermissions().length>0
                    ||!guard.catalogPublication().isEmpty()||!guard.recordId().isEmpty()
                    ||!guard.target().isEmpty()||guard.parentKey().length>0)
                    throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.INVALID_SERVICE_OPERATION_DECLARATION, null);
                if(sql.getParameterMappings().stream().noneMatch(param->param.getProperty().equals(guard.tenant())))
                    throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.SERVICE_TENANT_BINDING_MISSING, null);
                var keys=new ArrayList<String>();
                for(String path:guard.serviceKeys()){
                    if(sql.getParameterMappings().stream().noneMatch(param->param.getProperty().equals(path)))
                        throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.SERVICE_KEY_BINDING_MISSING, null);
                    if(!(parameters.getValue(path) instanceof String key))
                        throw new SecurityException("SCOPED_WRITE_PLAN_REQUIRED");
                    keys.add(key);
                }
                if (guard.serviceRead()) {
                    if (!select) throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.SERVICE_READ_REQUIRES_SELECT, null);
                    scopedWrites.requireServiceRead(tenant,guard.serviceOperation(),keys);
                } else {
                    scopedWrites.requireServiceOperation(tenant,guard.serviceOperation(),keys);
                }
                return;
            }
            if(!guard.catalogPublication().isEmpty()){
                if(guard.operationPermissions().length>0||!guard.recordId().isEmpty()
                    ||!guard.target().isEmpty()||guard.parentKey().length>0)
                    throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.INVALID_CATALOG_PUBLICATION_DECLARATION, null);
                scopedWrites.requireCatalogPublication(tenant,guard.catalogPublication());
                return;
            }
            if(guard.operationPermissions().length>0){
                if(!guard.recordId().isEmpty()||!guard.target().isEmpty()||guard.parentKey().length>0)
                    throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.INVALID_OPERATION_PERMISSIONS_DECLARATION, null);
                scopedWrites.requireOperation(tenant,guard.operationPermissions());
                return;
            }
            if(readFallback&&sql.getParameterMappings().stream().noneMatch(p->p.getProperty().equals(guard.recordId())))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.READ_FALLBACK_RECORD_BINDING_MISSING, null);
            var record=UUID.fromString(String.valueOf(parameters.getValue(guard.recordId())));
            if(guard.parentKey().length>0){
                if(!guard.target().isEmpty())throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.CONFLICTING_PARENT_KEY_AND_TARGET, null);
                var parentKeys=new ArrayList<String>();
                for(String path:guard.parentKey()){
                    if(!(parameters.getValue(path) instanceof String key))
                        throw new SecurityException("SCOPED_WRITE_PLAN_REQUIRED");
                    parentKeys.add(key);
                }
                scopedWrites.requireParentKey(tenant,record,guard.resource(),guard.actions(),parentKeys);
                return;
            }
            boolean bindTarget=!guard.target().isEmpty();
            var target=bindTarget?parameters.getValue(guard.target()):null;
            scopedWrites.require(tenant,record,guard.resource(),guard.actions(),
                target==null?null:UUID.fromString(target.toString()),bindTarget);
        }
    }

    /** 组织聚合 SQL 使用二进制租户 UUID；主档 Mapper 使用规范文本 UUID。 */
    private UUID scopeTenant(Object value){
        if(value instanceof byte[] bytes && bytes.length==16){
            var buffer=java.nio.ByteBuffer.wrap(bytes);
            return new UUID(buffer.getLong(),buffer.getLong());
        }
        return UUID.fromString(String.valueOf(value));
    }

    /** 本人读取只能消费当前认证请求的账号与本人数据，禁止仅凭自行构造的 Mapper 参数查询。 */
    private void verifyOwnerRead(GuardedScope guard,BoundSql sql,org.apache.ibatis.reflection.MetaObject parameters,boolean select){
        String path=guard.ownerRead();
        if(!select||!(parameters.getValue(path) instanceof ScopedSql.OwnerPredicate owner)
            ||!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request)
            ||!(request.getRequest().getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context)
            ||!sameScopeTenant(parameters.getValue(guard.tenant()),context.tenantId())
            ||!context.accountId().toString().equals(owner.account())
            ||(owner.personColumn()!=null&&!Objects.equals(Objects.toString(context.personId(),null),owner.person()))
            ||!sql.getSql().contains(ScopedSql.fragment(owner.sql()))
            ||sql.getParameterMappings().stream().noneMatch(mapping->mapping.getProperty().equals(guard.tenant())))
            throw new SecurityException("SCOPED_SQL_OWNER_REQUIRED");
        for(int i=0;i<owner.parameters().size();i++){
            String expected=path+".parameters["+i+"]";
            if(sql.getParameterMappings().stream().noneMatch(mapping->mapping.getProperty().equals(expected)))
                throw new SecurityException("SCOPED_SQL_BINDING_REQUIRED");
        }
    }

    private boolean sameScopeTenant(Object parameter,UUID expected){
        if(expected==null)return false;
        if(parameter instanceof byte[] bytes)return Arrays.equals(bytes,java.nio.ByteBuffer.allocate(16)
            .putLong(expected.getMostSignificantBits()).putLong(expected.getLeastSignificantBits()).array());
        return expected.toString().equals(String.valueOf(parameter));
    }

    private static List<String> scheduledReadAuthorities(Class<?> mapper, String statementName) {
        return Arrays.stream(mapper.getMethods()).filter(method -> method.getName().equals(statementName))
            .map(method -> method.getAnnotation(ScheduledTenantRead.class)).filter(Objects::nonNull)
            .map(ScheduledTenantRead::value).distinct().toList();
    }

    private void verifyScheduledQuery(org.apache.ibatis.mapping.MappedStatement statement, Object parameters)
            throws ClassNotFoundException {
        var id = statement.getId();
        var split = id.lastIndexOf('.');
        var mapper = Class.forName(id.substring(0, split));
        if (!mapper.isAnnotationPresent(TenantAggregateScoped.class)) return;
        var authorities = scheduledReadAuthorities(mapper, id.substring(split + 1));
        if (authorities.isEmpty()) return;
        var context = authorities.size() == 1 ? TransactionalScheduledTenantReadScope.current(authorities.getFirst()) : null;
        if (context == null) throw new IllegalStateException("Verified tenant context required");
        if (!(parameters instanceof Map<?,?> map) || !(map.get("__verifiedTenant") instanceof byte[] tenant)
                || !sameScopeTenant(tenant, context.tenantId())) {
            throw new SecurityException("Mapper tenant does not match verified context");
        }
    }

    @Override public Object intercept(Invocation invocation) throws Throwable {
        if (invocation.getTarget() instanceof org.apache.ibatis.executor.Executor) {
            Object executor=invocation.getTarget();
            var executorMeta=SystemMetaObject.forObject(executor);
            if(executor instanceof org.apache.ibatis.executor.CachingExecutor) executor=executorMeta.getValue("delegate");
            if(!(executor instanceof org.apache.ibatis.executor.SimpleExecutor))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.UNSUPPORTED_EXECUTOR, null);
            if(invocation.getMethod().getName().equals("update") && invocation.getArgs().length > 0 &&
                invocation.getArgs()[0] instanceof org.apache.ibatis.mapping.MappedStatement mapped &&
                mapped.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.FLUSH)
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.EXPLICIT_BATCH_FLUSH, null);
            if (invocation.getMethod().getName().equals("update")
                    && TransactionalScheduledTenantReadScope.currentSubject() != null) {
                throw new SecurityException("SCHEDULED_TENANT_READ_ONLY");
            }
            if (invocation.getMethod().getName().equals("query") && RequestContextHolder.getRequestAttributes() == null
                    && invocation.getArgs()[0] instanceof org.apache.ibatis.mapping.MappedStatement mapped) {
                // Executor 阶段先校验，防止事务内 Mapper 缓存复用已经退出的后台读取范围。
                verifyScheduledQuery(mapped, invocation.getArgs()[1]);
            }
            return invocation.proceed();
        }
        var handler=(StatementHandler)invocation.getTarget();
        var meta=SystemMetaObject.forObject(handler);
        var statement=(org.apache.ibatis.mapping.MappedStatement)meta.getValue("delegate.mappedStatement");
        String namespace=statement.getId().substring(0,statement.getId().lastIndexOf('.'));
        Class<?> mapper=Class.forName(namespace);
        // 启动核对读取跨租户配置。只接受组合应用指定的只读事务，HTTP 请求不能进入。
        if (mapper == DeclarationReferenceMapper.class &&
            (statement.getSqlCommandType() != org.apache.ibatis.mapping.SqlCommandType.SELECT
                || !handler.getBoundSql().getParameterMappings().isEmpty()
                || RequestContextHolder.getRequestAttributes() != null
                || !TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !"businessObjectDeclarationScan".equals(TransactionSynchronizationManager.getCurrentTransactionName()))) {
            throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.DECLARATION_SCAN_REQUIRES_STARTUP_TRANSACTION, null);
        }
        var declaration=mapper.getAnnotation(TenantScoped.class);
        var aggregate=mapper.getAnnotation(TenantAggregateScoped.class);
        // 未展开的范围位置表明当前会话未装配公共查询驱动，避免把它当普通 SQL 注释执行。
        if(handler.getBoundSql().getSql().contains("/*appnexus-bind:"))
            throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.SCOPE_PLACEHOLDER_NOT_EXPANDED, null);
        verifyScope(mapper,statement.getId(),handler.getBoundSql(),
            statement.getSqlCommandType()==org.apache.ibatis.mapping.SqlCommandType.SELECT);
        var sql=handler.getBoundSql().getSql();
        String normalized=sql.trim().replaceAll("\s+"," ").toLowerCase(Locale.ROOT);
        if(declaration==null && aggregate!=null) {
            String statementName=statement.getId().substring(statement.getId().lastIndexOf('.')+1);
            if(!Set.of(aggregate.statements()).contains(statementName))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.AGGREGATE_STATEMENT_OUTSIDE_ALLOWLIST, null);
            var allowed=Arrays.stream(aggregate.tables()).map(value->value.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());
            if(allowed.isEmpty() || allowed.stream().anyMatch(value->!value.matches("[a-z][a-z0-9_]*")))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.INVALID_AGGREGATE_TABLE_ALLOWLIST, null);
            Set<String> referenced;
            try { referenced=net.sf.jsqlparser.util.TablesNamesFinder.findTables(normalized).stream()
                .map(value->value.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet()); }
            catch(net.sf.jsqlparser.JSQLParserException unsupported) {
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.AGGREGATE_SQL_PARSE_FAILED, unsupported);
            }
            if(referenced.isEmpty() || !allowed.containsAll(referenced))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.AGGREGATE_TABLE_OUTSIDE_ALLOWLIST, null);
            var attributes=RequestContextHolder.getRequestAttributes();
            VerifiedTenantContext context = null;
            if (attributes instanceof ServletRequestAttributes request
                    && request.getRequest().getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext verified) {
                context = verified;
            } else if (attributes == null && aggregate.requireTenantMatch()
                    && statement.getSqlCommandType() == org.apache.ibatis.mapping.SqlCommandType.SELECT) {
                var authorities = scheduledReadAuthorities(mapper, statementName);
                if (authorities.size() == 1) {
                    context = TransactionalScheduledTenantReadScope.current(authorities.getFirst());
                }
            }
            if (context == null) throw new IllegalStateException("Verified tenant context required");
            BoundSql boundSql=handler.getBoundSql();
            if(boundSql.getParameterMappings().stream().noneMatch(mapping->mapping.getProperty().equals("__verifiedTenant")))
                throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.AGGREGATE_TENANT_BINDING_MISSING, null);
            byte[] trustedTenant=java.nio.ByteBuffer.allocate(16)
                .putLong(context.tenantId().getMostSignificantBits()).putLong(context.tenantId().getLeastSignificantBits()).array();
            // 已迁移业务端口传递的是可信租户；不允许以A的业务权限执行B上下文重新绑定后的查询。
            if(aggregate.requireTenantMatch()){
                Object supplied=boundSql.getParameterObject() instanceof Map<?,?> parameters?parameters.get("__verifiedTenant"):null;
                if(!(supplied instanceof byte[] bytes)||!Arrays.equals(bytes,trustedTenant))
                    throw new SecurityException("Mapper tenant does not match verified context");
            }
            boundSql.setAdditionalParameter("__verifiedTenant",trustedTenant);
            return invocation.proceed();
        }
        if(declaration==null) {
            var platform = mapper.getAnnotation(PlatformScoped.class);
            if(platform != null) {
                var allowed = Set.of(platform.tables());
                if(allowed.isEmpty()) throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.PLATFORM_ALLOWLIST_MISSING, null);
                // 仅编码 Mapper 的固定数据库时钟可不访问表；不允许任意常量查询、会话变量或客户端 SQL。
                if(statement.getId().equals("com.appnexus.platform.persistence.businessobject.coding.CodingMapper.now")
                    &&statement.getSqlCommandType()==org.apache.ibatis.mapping.SqlCommandType.SELECT
                    &&normalized.equals("select current_timestamp(6)")&&handler.getBoundSql().getParameterMappings().isEmpty())
                    return invocation.proceed();
                Set<String> referenced;
                try { referenced = net.sf.jsqlparser.util.TablesNamesFinder.findTables(normalized).stream()
                    .map(name -> name.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet()); }
                catch (net.sf.jsqlparser.JSQLParserException unsupported) {
                    throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.PLATFORM_SQL_PARSE_FAILED, unsupported);
                }
                if(referenced.isEmpty() || !allowed.containsAll(referenced))
                    throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.PLATFORM_TABLE_OUTSIDE_ALLOWLIST, null);
                return invocation.proceed();
            }
            throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.SCOPE_DECLARATION_MISSING, null);
        }
        var attributes=RequestContextHolder.getRequestAttributes();
        if(!(attributes instanceof ServletRequestAttributes request) ||
            !(request.getRequest().getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext context))
            throw new IllegalStateException("Verified tenant context required");
        String table=declaration.table();
        if(!table.matches("[a-z][a-z0-9_]*")) throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.INVALID_TENANT_TABLE_DECLARATION, null);
        BoundSql boundSql=handler.getBoundSql();
        // 固定形状与占位符数量完全一致才执行，OR/UNION/注释/联表等不能夹带进入。
        var allowed=Set.of(
            "select id, name from "+table+" where tenant_id = ? order by name",
            "select bin_to_uuid(id) as id, name from "+table+" where tenant_id = ? order by name",
            "select bin_to_uuid(id) as id, name from "+table+" where tenant_id = ? and id = uuid_to_bin(?)",
            "select id, value from "+table+" where tenant_id = ? and id = ?",
            "insert into "+table+" (tenant_id, id, name) values (?, uuid_to_bin(?), ?)",
            "insert into "+table+" (tenant_id, id, value) values (?, ?, ?)",
            "update "+table+" set name = ? where tenant_id = ? and id = uuid_to_bin(?)",
            "update "+table+" set value = ? where tenant_id = ? and id = ?",
            "delete from "+table+" where tenant_id = ? and id = uuid_to_bin(?)",
            "delete from "+table+" where tenant_id = ? and id = ?");
        if(!allowed.contains(normalized)) throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.UNSUPPORTED_TENANT_SQL_SHAPE, null);
        var mappings=boundSql.getParameterMappings();
        int tenantIndex=normalized.startsWith("update")?1:0;
        int expected=normalized.startsWith("select") && normalized.endsWith("order by name") ? 1 :
            (normalized.startsWith("insert")||normalized.startsWith("update")?3:2);
        if(mappings.size()!=expected || !mappings.get(tenantIndex).getProperty().equals("__verifiedTenant"))
            throw AppException.contract(SCOPE_CONTRACT, ScopeFailure.TENANT_BINDING_MISSING, null);
        // additionalParameter 优先于客户端参数对象，不能从请求体覆盖租户条件。
        boundSql.setAdditionalParameter("__verifiedTenant",java.nio.ByteBuffer.allocate(16)
            .putLong(context.tenantId().getMostSignificantBits()).putLong(context.tenantId().getLeastSignificantBits()).array());
        return invocation.proceed();
    }
}
