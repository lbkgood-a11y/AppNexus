package com.appnexus.platform.audit;
import java.util.*;
import java.time.Instant;
import com.appnexus.platform.tenant.VerifiedTenantContext;
/** 统一受权审计只读公开用例，不返回业务正文、凭据或授权JSON。 */
public interface AuditQueries {
    /**
     * 业务操作本地化显示名称，来自统一对象声明的静态投影。
     * @param nameZh 中文操作名称
     * @param nameEn 英文操作名称
     */
    public record ActionLabel(String nameZh, String nameEn) {}

    /** 审计摘要；目标受字段隐藏策略时为 null，traceId 未采集时为 null，未登记操作本地化名称为 null。 */
    public record Entry(String source,String eventId,String actor,String action,String actionNameZh,String actionNameEn,String target,String traceId,Integer status,Long responseTimeMs,Instant occurredAt,String outcome,String reasonCode){}
    /** 可选的服务器端精确筛选。from 包含起点，until 排除终点；时间为 UTC Instant。 */
    public record Criteria(String traceId, Instant from, Instant until, String eventActor, String action, String outcome) {
        /** @param traceId 32 位可选精确编号 @return 原列表的默认查询条件 */
        public static Criteria traceOnly(String traceId) { return new Criteria(traceId,null,null,null,null,null); }
    }

    /** 固定分页契约，items/total 使用完全一致的租户边界。 */
    public record Page(List<Entry> items,long total,int page,int pageSize){}

 /** @param actor 可信平台账号 @param tenant 目标租户可空，null为平台审计 @param page 1至100000 @param size 1至100 @return 原元数据摘要分页 */
 default Page platform(UUID actor,UUID tenant,int page,int size){return platform(actor,tenant,page,size,null);}
 /** 平台授权范围内按可选的 32 位十六进制追踪编号精确查询。 */
 default Page platform(UUID actor,UUID tenant,int page,int size,String traceId) {
  return platformSearch(actor,tenant,page,size,Criteria.traceOnly(traceId));
 }
 /** @param criteria 已解析的查询条件，仅在现有授权范围内匹配 */
 Page platformSearch(UUID actor,UUID tenant,int page,int size,Criteria criteria);
 /** @param context 可信当前租户及成员，不接受目标租户覆盖 @param page 1至100000 @param size 1至100 @return 原元数据摘要分页 */
 default Page tenant(VerifiedTenantContext context,int page,int size){return tenant(context,page,size,null);}
 /** 当前可信租户内按可选的 32 位十六进制追踪编号精确查询。 */
 Page tenant(VerifiedTenantContext context,int page,int size,String traceId);
 /** 稳定业务拒绝，HTTP映射留在API边界。 */
 final class Rejection extends com.appnexus.error.ProtocolRejection {
  /** @param status 原HTTP拒绝状态 @param code 原稳定业务码 */
  public Rejection(int status,String code){super(code,status);}
 }
}
