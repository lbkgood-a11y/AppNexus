package com.appnexus.platform.businessobject.internal.application.execution;

import com.appnexus.contracts.businessobject.*;
import com.appnexus.platform.businessobject.BusinessObjectUseCases;
import com.appnexus.platform.businessobject.port.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.appnexus.contracts.businessobject.BusinessObjects.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 经公开装配入口验证检查与执行分派的一致性，不访问真实记录或发起命令。 */
class ReadinessTest {
  private final ConfigurationStore store = mock(ConfigurationStore.class);
  private final ConfigurationCodec codec = mock(ConfigurationCodec.class);
  private final BusinessObjectPlatform platform = mock(BusinessObjectPlatform.class);
  private final Provider provider = mock(Provider.class);
  private final Context context = new Context("tenant", "actor", "request");
  private final PageOperation page = new PageOperation("test", "/test", "测试", "Test", "GET", "/api/test");
  private final InteractionContract.Capability business = new InteractionContract.Capability(
      InteractionContract.Service.BUSINESS, InteractionContract.Completion.SYNCHRONOUS,
      "action", "", List.of(), Set.of(), "Example", 1);

  ReadinessTest() {
    // 以独立创建能力进入 L3，保留各操作是否需要绑定的原始判断。
    var creation = mock(CreationPort.class);
    when(creation.schema()).thenReturn(new CreationSchema(1, Map.of("code", "TEXT"),
        Map.of("code", "TEXT"), Set.of("code"), "", true));
    when(provider.creationPort()).thenReturn(creation);
    when(platform.tenantAdministrator(context)).thenReturn(true);
    when(store.tenantGranted("tenant", "Example")).thenReturn(true);
    when(store.typeEnabled("Example")).thenReturn(true);
  }

  private Operation operation(String code, PageOperation entry, InteractionContract.Capability... services) {
    return new Operation(code, "测试", "Test", "test:read", "Example." + code, entry, List.of(),
        new InteractionContract("Example." + code, 1, "Example", code, "测试", "Test",
            InteractionContract.Trigger.USER_ACTION, List.of(services)));
  }

  private List<Check> inspect(Operation... operations) {
    when(provider.descriptor()).thenReturn(new Descriptor("Example", "测试", "Test", "test", 1,
        Category.MASTER_DATA, List.of(), List.of(operations)));
    return BusinessObjectUseCases.configuration(store, mock(ConfigurationTransaction.class), codec, platform,
        () -> null, List.of(provider), () -> null).readiness(context, "Example");
  }

  /** 直接命令与专用 API 不需要发布绑定，五个页面操作只有十项适用。 */
  @Test void commandsAndDedicatedApis() {
    var runtime = mock(BusinessObjectCommandRuntime.class);
    when(provider.commandOperations()).thenReturn(Set.of("list"));
    when(provider.commandRuntime()).thenReturn(runtime);
    when(runtime.inputTypes()).thenReturn(Map.of("list", String.class));
    var checks = inspect(operation("list", page), operation("create", page), operation("edit", page),
        operation("history", page), operation("status", page));
    assertThat(checks).filteredOn(c -> c.status() != CheckStatus.NOT_APPLICABLE).hasSize(10).allMatch(Check::ready);
    assertThat(checks).filteredOn(c -> c.status() == CheckStatus.NOT_APPLICABLE).hasSize(5)
        .allMatch(c -> c.code().equals("PUBLISHED_BINDING") && !c.ready());
    verify(store, never()).publishedConfigurationState(any(), any());
    verify(runtime, never()).execute(any(), any(), any());
  }

  /** 无页面和被禁用的入口必须区分，别名仍受相同管控。 */
  @Test void disabledAliasIsNotAnAbsentPage() {
    var op = operation("list", null);
    var alias = new Operation("list", "查询", "List", "test:read", op.operationId(), null,
        List.of(new OperationAlias("Example.list@old", page)), op.interaction());
    when(store.disabledOperations("Example")).thenReturn(List.of(Map.of("disabled_operations", "off")));
    when(codec.operations("off")).thenReturn(List.of("Example.list@old"));
    assertThat(inspect(alias, operation("api", null))).filteredOn(c -> c.code().equals("PAGE_RELATION"))
        .extracting(Check::status).containsExactly(CheckStatus.FAILED, CheckStatus.NOT_APPLICABLE);
  }

  /** 显式 BUSINESS 服务仍需发布，陈旧版本、错误服务不可作为有效绑定。 */
  @Test void bindingMustMatchVersionAndService() {
    var op = operation("start", page, business);
    assertThat(inspect(op)).extracting(Check::status).contains(CheckStatus.PENDING_CONFIGURATION);
    when(store.publishedConfigurationState("tenant","Example"))
        .thenReturn(List.of(Map.of("published", "snapshot", "published_version", 2)));
    when(store.descriptorVersion("tenant","Example",2)).thenReturn(0,1);
    assertThat(inspect(op)).extracting(Check::status).contains(CheckStatus.FAILED);
    when(codec.bindings("snapshot")).thenReturn(List.of(binding("PRINT")));
    assertThat(inspect(op)).extracting(Check::status).contains(CheckStatus.FAILED);
    when(codec.bindings("snapshot")).thenReturn(List.of(binding("BUSINESS")));
    assertThat(inspect(op)).allMatch(Check::ready);
  }

  private Binding binding(String service) {
    return new Binding("id","测试",null,0,List.of(),"start",service,"Example.start",null);
  }

  /** 已声明命令缺少实现时不得被空能力掩盖。 */
  @Test void missingCommandFails() {
    when(provider.commandOperations()).thenReturn(Set.of("list"));
    assertThat(inspect(operation("list",page))).anyMatch(c -> c.code().equals("COMMAND_UNAVAILABLE") && !c.ready());
  }

  /** 未授权的租户不得借检查读取平台状态和租户绑定。 */
  @Test void deniedBeforeReadingState() {
    when(store.tenantGranted("tenant","Example")).thenReturn(false);
    assertThatThrownBy(() -> inspect(operation("start",page,business))).isInstanceOf(Rejection.class);
    verify(store,never()).typeEnabled(any());
    verify(store,never()).publishedConfigurationState(any(),any());
  }

  /** 定时触发走独立协议，无页面且不接受用户绑定；对象停用仍作为真实失败保留。 */
  @Test void scheduledOperationDoesNotRequireUserBinding() {
    var scheduled = new Operation("schedule","定时","Schedule","test:read","Example.schedule",null,List.of(),
        new InteractionContract("Example.schedule",1,"Example","schedule","定时","Schedule",
            InteractionContract.Trigger.SCHEDULE,List.of(business)));
    when(store.typeEnabled("Example")).thenReturn(false);
    assertThat(inspect(scheduled)).extracting(Check::status)
        .containsExactly(CheckStatus.FAILED,CheckStatus.NOT_APPLICABLE,CheckStatus.NOT_APPLICABLE);
  }

  /** 仅跟随已发布策略核查专业依赖，未选择的可选服务不能增加分母。 */
  @Test void onlySelectedDependenciesCount() {
    var workflow = new InteractionContract.Capability(InteractionContract.Service.WORKFLOW,
        InteractionContract.Completion.CALLBACK,"approval","approve",List.of(),Set.of("approved"),"Approval",1);
    var print = new InteractionContract.Capability(InteractionContract.Service.PRINT,
        InteractionContract.Completion.CONFIRMATION,"print","",List.of(),Set.of(),"Print",1);
    var op = operation("start",page,business,workflow,print);
    when(store.publishedConfigurationState("tenant","Example"))
        .thenReturn(List.of(Map.of("published","snapshot","published_version",2)));
    when(store.descriptorVersion("tenant","Example",2)).thenReturn(1);
    when(codec.bindings("snapshot")).thenReturn(List.of(binding("BUSINESS")));
    assertThat(inspect(op)).hasSize(3).allMatch(Check::ready);
    when(codec.bindings("snapshot")).thenReturn(List.of(new Binding("id","审批","flow",1,List.of(),
        "start","WORKFLOW","Example.start",null)));
    assertThat(inspect(op)).hasSize(4).anyMatch(c -> c.code().equals("WORKFLOW_VERSION") && !c.ready());
    when(codec.bindings("snapshot")).thenReturn(List.of(new Binding("id","打印",null,0,List.of(),
        "start","PRINT","Example.start","scene")));
    assertThat(inspect(op)).hasSize(5)
        .anyMatch(c -> c.code().equals("PRINT_SCENE") && c.status()==CheckStatus.FAILED)
        .anyMatch(c -> c.code().equals("RENDERER_ONLINE") && c.status()==CheckStatus.UNCHECKED);
  }
}
