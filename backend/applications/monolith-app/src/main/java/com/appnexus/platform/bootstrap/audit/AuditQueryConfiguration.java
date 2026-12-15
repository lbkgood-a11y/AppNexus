package com.appnexus.platform.bootstrap.audit;
import com.appnexus.contracts.businessobject.BusinessObjects;
import com.appnexus.platform.audit.*;
import com.appnexus.platform.audit.port.AuditRecords;
import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.tenant.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.context.annotation.*;
/** 审计公开用例装配，不承担权限或查询规则；启动期从唯一业务对象声明投影操作中英文名称。 */
@Configuration(proxyBeanMethods=false)
public class AuditQueryConfiguration {
 /**
  * @param records 固定存储
  * @param platform 平台管理资格
  * @param access 功能授权
  * @param tenants 租户成员
  * @param fields 实时统一字段保护
  * @param providers 全站唯一业务对象声明集合，用于投影稳定操作标识的中英文可读名称
  * @return 原统一审计查询
  */
 @Bean public AuditQueries auditQueries(AuditRecords records,PlatformAdministration platform,AccessAuthorization access,TenantAccess tenants,com.appnexus.platform.authorization.FieldProtection fields,List<BusinessObjects.Provider> providers){
  var labels=new LinkedHashMap<String,AuditQueries.ActionLabel>();
  for(var provider:providers){
   var descriptor=provider.descriptor();
   for(var operation:descriptor.operations()){
    labels.putIfAbsent(operation.operationId(),new AuditQueries.ActionLabel(
        formatZh(descriptor.nameZh(),operation.nameZh()),
        formatEn(descriptor.nameEn(),operation.nameEn())));
    for(var alias:operation.aliases()){
     String zh=alias.pageOperation()!=null&&alias.pageOperation().nameZh()!=null?alias.pageOperation().nameZh():operation.nameZh();
     String en=alias.pageOperation()!=null&&alias.pageOperation().nameEn()!=null?alias.pageOperation().nameEn():operation.nameEn();
     labels.putIfAbsent(alias.operationId(),new AuditQueries.ActionLabel(
         formatZh(descriptor.nameZh(),zh),
         formatEn(descriptor.nameEn(),en)));
    }
   }
  }
  return AuditUseCases.queries(records,platform,access,tenants,fields,Map.copyOf(labels));
 }

 private static String formatZh(String objectName,String actionName){
  if(actionName==null||actionName.isBlank())return objectName;
  if(objectName==null||objectName.isBlank()||actionName.startsWith(objectName))return actionName;
  return objectName+" · "+actionName;
 }

 private static String formatEn(String objectName,String actionName){
  if(actionName==null||actionName.isBlank())return objectName;
  if(objectName==null||objectName.isBlank()
      ||actionName.toLowerCase(Locale.ROOT).startsWith(objectName.toLowerCase(Locale.ROOT)))return actionName;
  return objectName+" · "+actionName;
 }
}
