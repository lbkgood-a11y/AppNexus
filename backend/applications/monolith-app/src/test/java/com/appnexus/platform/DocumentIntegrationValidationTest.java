package com.appnexus.platform;
import com.appnexus.contracts.businessobject.BusinessObjects.*;

import com.appnexus.contracts.businessobject.InteractionContract;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** 通用装配校验测试真实路径模式与权限目录，不以某一业务调用成功代替集成声明校验。 */
class BusinessObjectIntegrationValidationTest {
  private Operation approvalOperation(){
    return new com.appnexus.masterdata.adapter.integration.product.ProductApprovalDeclaration().descriptor().operations().getFirst();
  }
  private Provider provider(Operation action){
    return new Provider(){
      @Override public Descriptor descriptor(){return new Descriptor("ProductApproval","商品审核","Product approval","master-data",1,Category.TRANSACTION,List.of(),List.of(action));}
      @Override public com.appnexus.contracts.businessobject.BusinessObjectRuntime runtime(){
        return mock(com.appnexus.contracts.businessobject.BusinessObjectRuntime.class);
      }
    };
  }

  /** 已声明公共能力的对象缺少实际运行端口时，连启动目录也不得暴露该能力。 */
  @Test void unassembledCapabilityFailsClosed(){
    var action=approvalOperation();
    Provider declaration=()->provider(action).descriptor();
    assertThatThrownBy(()->new BusinessObjectIntegrationValidation()
        .validateDocumentIntegration(List.of(declaration),mock(RequestMappingHandlerMapping.class))
        .afterSingletonsInstantiated())
        .hasMessage("BUSINESS_OBJECT_RUNTIME_REQUIRED:"+action.operationId());
  }
  @Test void registeredPageAndHandlerPass() throws Exception {
    var mappings=mock(RequestMappingHandlerMapping.class);
    var controller=com.appnexus.masterdata.adapter.web.product.ProductApprovalController.class;
    var operation=approvalOperation();
    var handler=Arrays.stream(controller.getMethods())
        .filter(candidate->Arrays.stream(candidate.getAnnotationsByType(com.appnexus.contracts.operation.OperationBinding.class))
            .anyMatch(binding->binding.id().equals(operation.operationId()))).findFirst().orElseThrow();
    when(mappings.getHandlerMethods()).thenReturn(Map.of(
        RequestMappingInfo.paths(operation.pageOperation().apiPath()).methods(RequestMethod.POST).build(),
        new org.springframework.web.method.HandlerMethod(mock(controller),handler)));
    assertThatCode(()->new BusinessObjectIntegrationValidation().validateDocumentIntegration(List.of(provider(approvalOperation())),mappings).afterSingletonsInstantiated()).doesNotThrowAnyException();
  }
  @Test void missingHandlerFailsClosed(){
    var mappings=mock(RequestMappingHandlerMapping.class);when(mappings.getHandlerMethods()).thenReturn(Map.of());
    assertThatThrownBy(()->new BusinessObjectIntegrationValidation().validateDocumentIntegration(List.of(provider(approvalOperation())),mappings).afterSingletonsInstantiated()).hasMessageContaining("BUSINESS_OBJECT_API_REGISTRATION_INVALID");
  }
  @Test void unknownPageDoesNotBecomeConfigurable(){
    var a=approvalOperation();var wrong=new Operation(a.operationCode(),a.nameZh(),a.nameEn(),a.permissionCode(),a.operationId(),new PageOperation("unknown","/unknown","未知","Unknown","POST","/api/master-data/product/{id}/approval"),java.util.List.of(),a.interaction());
    assertThatThrownBy(()->new BusinessObjectIntegrationValidation().validateDocumentIntegration(List.of(provider(wrong)),mock(RequestMappingHandlerMapping.class)).afterSingletonsInstantiated()).hasMessageContaining("BUSINESS_OBJECT_PAGE_PERMISSION_REGISTRATION_INVALID");
  }
  /** 专业服务目录必须来自同一声明，打印字段改动不得只更新某一个目录。 */
  @Test void printingDirectoryProjectsCanonicalInteraction() {
    var action=approvalOperation();
    var fields=List.of(new Field("documentNumber","单据编号","Document number","TEXT","",true));
    var capability=new InteractionContract.Capability(InteractionContract.Service.PRINT,
        InteractionContract.Completion.CONFIRMATION,"approvalPrint","detail",fields,Set.of(),"approval.print",1);
    var print=new Operation("print","打印","Print",action.permissionCode(),"ProductApproval.print",
        action.pageOperation(),List.of(),new InteractionContract("ProductApproval.print",1,"ProductApproval","print","打印","Print",
            InteractionContract.Trigger.USER_ACTION,List.of(capability)));
    var provider = new com.appnexus.platform.bootstrap.businessobject.BusinessObjectConfiguration()
        .interactionPrintContracts(List.of(provider(print)));
    var contract = provider.contracts().getFirst();
    assertThat(contract.get("code")).isEqualTo(capability.dataContract());
    assertThat((List<?>)contract.get("fields")).hasSize(capability.fields().size());
    assertThat(contract.toString()).contains("documentNumber");
  }

  /** 声明不支持的完成方式必须在构建时失败，不能误报已经同步完成审批。 */
  @Test void unsupportedServiceCompletionFailsClosed() {
    assertThatThrownBy(() -> new com.appnexus.contracts.businessobject.InteractionContract.Capability(
        com.appnexus.contracts.businessobject.InteractionContract.Service.WORKFLOW,
        com.appnexus.contracts.businessobject.InteractionContract.Completion.SYNCHRONOUS,
        "productApproval","approval",List.of(),Set.of("APPROVED"), "product.approval", 1))
        .hasMessage("INTERACTION_COMPLETION_UNSUPPORTED");
  }

  /** 已声明的类型化操作漏接运行端口时阻止装配。 */
  @Test void typedCommandWithoutRuntimeFailsAtStartup(){
    Provider declaration=new Provider(){
      @Override public Descriptor descriptor(){return provider(approvalOperation()).descriptor();}
      @Override public Set<String> commandOperations(){return Set.of("submit");}
    };
    assertThatThrownBy(()->new BusinessObjectIntegrationValidation()
        .validateDocumentIntegration(List.of(declaration),mock(RequestMappingHandlerMapping.class))
        .afterSingletonsInstantiated())
        .hasMessage("BUSINESS_OBJECT_COMMAND_REGISTRATION_INVALID:ProductApproval");
  }

}
