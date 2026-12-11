package com.appnexus.masterdata.adapter.persistence.masterdata;
import com.appnexus.masterdata.domain.geography.GeographyStandards;
import com.appnexus.masterdata.adapter.persistence.GeographyMapper;
import java.util.UUID;
/** 标准地理初始化；固定Mapper只补缺失，不修改历史资源或覆盖租户定制。 */
public final class GeographyDefaults {
 private GeographyDefaults(){}
 /** @param mapper 同迁移/开通事务固定Mapper @param tenant 可信租户UUID @param actor 实际账号，历史迁移可空 */
 public static void seed(GeographyMapper mapper, UUID tenant, UUID actor) {
   String tenantId = tenant.toString();
   String account = actor == null ? null : actor.toString();
   // 每批最多 250 行，限制单条 SQL 的参数量，整批开通仍由调用方事务提交。
   int batchSize = 250;
   var countries = GeographyStandards.entries(false);
   for (int start = 0; start < countries.size(); start += batchSize) {
     mapper.seedCountries(tenantId, countries.subList(start, Math.min(start + batchSize, countries.size())), account);
   }
   var subdivisions = GeographyStandards.entries(true);
   for (int start = 0; start < subdivisions.size(); start += batchSize) {
     mapper.seedSubdivisions(tenantId, subdivisions.subList(start, Math.min(start + batchSize, subdivisions.size())), account);
   }
 }
}
