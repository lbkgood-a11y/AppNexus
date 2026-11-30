package com.appnexus.platform;
import com.appnexus.masterdata.adapter.integration.partner.BusinessPartnerDeclaration;
import com.appnexus.masterdata.adapter.web.masterdata.BusinessPartnerController;

import static org.assertj.core.api.Assertions.*;
import com.appnexus.platform.configuration.NavigationPages;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;

/** 页面、授权目录和业务接口的注册关系必须真实一致，不能只在单据目录填入展示字符串。 */
class BusinessObjectPageRegistrationTest {
  /** 页面别名必须独立于主操作及其他页面，防止启动目录校验拒绝整个应用。 */
  @Test void pageAliasesHaveUniqueIdentifiersWithinEachObject(){
    var descriptors=java.util.List.of(
        new com.appnexus.masterdata.adapter.integration.product.ProductDeclaration(null,null,null,null,null,null).descriptor(),
        new com.appnexus.platform.security.TenantMemberDeclaration().descriptor(),
        new com.appnexus.masterdata.adapter.web.organization.PersonDirectoryDeclaration().descriptor());
    for(var descriptor:descriptors){
      var ids=new java.util.HashSet<String>();
      for(var operation:descriptor.operations()){
        assertThat(ids.add(operation.operationId())).as(operation.operationId()).isTrue();
        for(var alias:operation.aliases())assertThat(ids.add(alias.operationId())).as(alias.operationId()).isTrue();
      }
    }
  }

  /** 客商维护及共用状态历史入口引用同一对象声明。 */
  @Test void partnerControllerReferencesOneAuthoritativeDeclaration(){
    var descriptor=new com.appnexus.masterdata.adapter.integration.partner.BusinessPartnerDeclaration().descriptor();
    var bindings=java.util.stream.Stream.of(
        com.appnexus.masterdata.adapter.web.masterdata.BusinessPartnerController.class,
        com.appnexus.masterdata.adapter.web.masterdata.MasterStatusHistoryController.class)
        .flatMap(controller->java.util.Arrays.stream(controller.getMethods()))
        .flatMap(method->java.util.Arrays.stream(method.getAnnotationsByType(com.appnexus.contracts.operation.OperationBinding.class)))
        .filter(binding->binding.id().startsWith(descriptor.objectType()+"."))
        .toList();
    assertThat(bindings).hasSize(descriptor.operations().size());
    for(var operation:descriptor.operations())assertThat(bindings).anySatisfy(binding->{
      assertThat(binding.id()).isEqualTo(operation.operationId());assertThat(binding.reference()).isTrue();
    });
  }
  /** 所有统一声明页面键必须映射真实路由，禁止将页面键拼成URL。 */
  @Test void unifiedObjectPagesUseRegisteredRoutes(){
    var objects=java.util.List.of(new com.appnexus.masterdata.adapter.integration.partner.BusinessPartnerDeclaration().descriptor(),new com.appnexus.masterdata.adapter.web.organization.OrganizationUnitDeclaration().descriptor(),new com.appnexus.platform.security.AccountDeclaration().descriptor(),new com.appnexus.platform.security.TenantMemberDeclaration().descriptor(),new com.appnexus.masterdata.adapter.web.organization.PersonDirectoryDeclaration().descriptor());
    var apiOnly=new java.util.ArrayList<String>();
    for(var object:objects)for(var action:object.operations()){
      var pages=new java.util.ArrayList<com.appnexus.contracts.businessobject.BusinessObjects.PageOperation>();
      if(action.pageOperation()!=null)pages.add(action.pageOperation());
      action.aliases().forEach(alias->pages.add(alias.pageOperation()));
      if(pages.isEmpty()){
        assertThat(action.supportedServices()).as(action.operationId()).isEmpty();
        apiOnly.add(action.operationId());
      }
      for(var operation:pages){
        var page=NavigationPages.findRoute(operation.pageKey());
        assertThat(page).as(action.operationId()).isNotNull();
        assertThat(operation.pagePath()).as(action.operationId()).isEqualTo(page.path());
      }
    }
    // 这些真实专用 API 无业务页面；入口继续由启动时操作契约门禁验证。
    assertThat(apiOnly).containsExactlyInAnyOrder(
        "Account.securityLogs","Account.operationDiagnostics","Account.sessionStatus",
        "Account.requestRecovery","Account.completeRecovery",
        "TenantMember.operationDiagnostics","TenantMember.nativeTenants","TenantMember.selectNativeTenant",
        "TenantMember.availableTenants","TenantMember.currentTenant","TenantMember.selectTenant",
        "TenantMember.workspaceContext");
    var account=NavigationPages.findRoute("account/profile");
    assertThat(account.scope()).isEqualTo(com.appnexus.platform.configuration.MenuManagement.Scope.AUTHENTICATED);
    assertThat(NavigationPages.find(account.key())).isNull();
    assertThat(NavigationPages.routes()).containsOnlyOnce(account);
  }
  /** 入仓通知查询操作声明引用真实仓储 Controller 及菜单路由。 */
  @Test void declaredApiMatchesRealControllerMapping() throws Exception {
    var declaration=new com.appnexus.bulkwarehousing.adapter.integration.WarehouseStockBalanceDeclaration();
    var action=declaration.descriptor().operations().stream()
        .filter(operation->operation.operationCode().equals("list_inbound_notices")).findFirst().orElseThrow();
    var controller=com.appnexus.bulkwarehousing.adapter.web.WarehouseQueryController.class;
    var handler=java.util.Arrays.stream(controller.getMethods())
        .filter(candidate->candidate.getName().equals("inboundNotices")).findFirst().orElseThrow();
    var page=NavigationPages.findRoute(action.pageOperation().pageKey());
    assertThat(page.path()).isEqualTo(action.pageOperation().pagePath());
    assertThat(handler.getAnnotation(org.springframework.web.bind.annotation.GetMapping.class).value())
        .containsExactly(action.pageOperation().apiPath());
    var binding=handler.getAnnotation(com.appnexus.contracts.operation.OperationBinding.class);
    assertThat(binding.id()).isEqualTo(action.operationId());
    assertThat(binding.reference()).isTrue();
  }
}
