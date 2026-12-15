package com.appnexus.platform.persistence.audit;
import com.appnexus.platform.audit.AuditRequestContext.Failure;
import com.appnexus.platform.audit.AuditRequestContext.WriteOutcome;
import java.util.*;
import com.appnexus.platform.audit.AuditQueries.Criteria;
import com.appnexus.platform.audit.port.AuditRecords;
import org.springframework.stereotype.Component;
/** 审计固定读模型存储适配，数据库时间在边界按UTC转Instant，不在应用泄漏JDBC类型。 */
@Component
public final class MyBatisAuditRecords implements AuditRecords, com.appnexus.platform.authorization.DataAccessDeclaration.Executor {
 /** @return 由原权限用例和该适配器的固定数据边界共同约束的资源编码 */
 @Override public java.util.Set<String> enforcedResources(){return java.util.Set.of("audit.platform", "audit.tenant");}
 private final AuditQueriesMapper mapper;
 /** @param mapper 原固定审计SQL映射 */
 public MyBatisAuditRecords(AuditQueriesMapper mapper){this.mapper=mapper;}
 public List<Map<String,Object>> platform(int size,long offset,Criteria filter){return stable(mapper.platform(size,offset,filter));}
 public long platformCount(Criteria filter){return mapper.platformCount(filter);}
 public List<Map<String,Object>> tenant(String tenant,int size,long offset,Criteria filter){return stable(mapper.tenant(tenant,size,offset,filter));}
 public long tenantCount(String tenant,Criteria filter){return mapper.tenantCount(tenant,filter);}
 /** 使用随机请求键回填已提交审计行的服务端响应耗时及状态。 */
 @Override
 public void complete(String requestKey,long elapsedMs,int status){
  mapper.completeAdministration(requestKey,elapsedMs,status);
  mapper.completeIntegration(requestKey,elapsedMs);
  mapper.completeParameters(requestKey,elapsedMs,status);
  mapper.completeAuthorization(requestKey,elapsedMs,status);
 }
 /** 在请求完成边界写入失败，不改变原业务事务。 */
 @Override
 public void appendFailure(Failure failure) {
  var tenant = failure.attempt().tenant();
  mapper.appendFailure(failure, tenant == null ? null : tenant.toString(), failure.attempt().actor().toString());
 }
 /** 在请求完成边界写入统一写操作审计，不改变原业务事务；重复请求由数据库条件去重跳过。 */
 @Override
 public void appendWriteOperation(WriteOutcome outcome) {
  var tenant = outcome.operation().tenant();
  mapper.appendWriteOperation(outcome, tenant == null ? null : tenant.toString(), outcome.operation().actor().toString());
 }
 private List<Map<String,Object>> stable(List<Map<String,Object>> rows){return rows.stream().map(row->{var result=new LinkedHashMap<String,Object>(row);Object at=result.get("occurred_at");if(at instanceof java.sql.Timestamp timestamp)result.put("occurred_at",timestamp.toInstant());else if(at instanceof java.time.LocalDateTime time)result.put("occurred_at",time.toInstant(java.time.ZoneOffset.UTC));return (Map<String,Object>)result;}).toList();}
}
