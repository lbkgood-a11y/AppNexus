package com.appnexus.platform.audit.port;
import java.util.*;
import com.appnexus.platform.audit.AuditQueries.Criteria;
import com.appnexus.platform.audit.AuditRequestContext;
/** 固定审计摘要存储输出端口，仅允许平台持久化实现，不开放自由表名或SQL。 */
public interface AuditRecords {
 /** @param size 1至100 @param offset 非负分页偏移 @return 平台审计最小投影 */
 List<Map<String,Object>> platform(int size,long offset,Criteria filter);
 /** @return 同平台过滤条件总数 */
 long platformCount(Criteria filter);
 /** @param tenant 可信租户UUID @param size 1至100 @param offset 非负分页偏移 @return 各分支独立强制租户的摘要 */
 List<Map<String,Object>> tenant(String tenant,int size,long offset,Criteria filter);
 /** @param tenant 同列表可信租户UUID @return 同过滤条件总数 */
 long tenantCount(String tenant,Criteria filter);
 /** 按服务端请求键回填响应耗时，键与外部可传播的 traceId 分离。
  * @param requestKey 同一 HTTP 请求内生成的唯一键
  * @param elapsedMs Servlet 安全链及应用处理耗时，毫秒，非负
  * @param status 实际 HTTP 响应状态
  */
 void complete(String requestKey,long elapsedMs,int status);
 /** @param failure 已结束的可信失败请求摘要；同请求存在已提交事件时保留业务提交事实 */
 void appendFailure(AuditRequestContext.Failure failure);
 /**
  * 在请求结束边界写入统一写操作审计摘要；若同请求已由专用审计表或失败审计表记录，则自动去重跳过。
  * @param outcome 已结束的可信写操作摘要，不含请求正文或敏感载荷
  */
 default void appendWriteOperation(AuditRequestContext.WriteOutcome outcome) {}
}
