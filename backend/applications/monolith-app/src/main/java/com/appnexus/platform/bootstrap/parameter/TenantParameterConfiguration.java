package com.appnexus.platform.bootstrap.parameter;
import com.appnexus.platform.configuration.*;
import com.appnexus.platform.configuration.port.*;
import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.tenant.TenantAccess;
import org.springframework.context.annotation.*;
/** 参数用例装配，不承担参数规则或授权决策。 */
@Configuration(proxyBeanMethods=false)
public class TenantParameterConfiguration {
 /** @param repository 固定存储端口 @param access 权威功能授权 @param tenants 权威成员状态 @param transaction 完整参数事务 @return 非敏感参数公开用例 */
 @Bean public TenantParameters tenantParameters(TenantParameterRepository repository,AccessAuthorization access,TenantAccess tenants,TenantParameterTransaction transaction){return TenantParameterUseCases.create(repository,access,tenants,transaction);}

 /** @param repository 固定平台存储 @param access 统一授权 @param transaction 共享目录与租户投影的同数据源事务 @return 平台共享字典维护用例 */
 @Bean public PlatformDictionaryManagement platformDictionaries(PlatformDictionaryRepository repository, AccessAuthorization access,
     TenantParameterTransaction transaction) {
   return PlatformDictionaryManagement.create(access, repository, transaction);
 }

 /** @return 复用平台统一授权、存储与事务的异常文案用例 */
 @Bean public ErrorMessageManagement errorMessages(ErrorMessageStore store,AccessAuthorization access,
     TenantParameterTransaction transaction){
   return ErrorMessageManagement.create(access,store,transaction);
 }
}
