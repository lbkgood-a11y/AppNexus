package com.appnexus.platform.businessobject.internal.domain.configuration;

import com.appnexus.contracts.businessobject.BusinessObjectCapabilities;
import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 业务对象分层与租户可配置资格的纯领域判定规则。
 * <p>仅依据唯一 Provider 的契约声明（管理域、分类、模块归属及已声明能力）推导对象分层，
 * 禁止按具体对象名称维护手工白名单或黑名单，也不访问数据库、身份或框架上下文。
 */
public final class ObjectGovernanceRules {
  /** 平台底座、安全治理与专业能力引擎模块；此类对象归为系统资源，不进入租户业务配置。 */
  private static final Set<String> PLATFORM_AND_ENGINE_MODULES = Set.of(
      "platform", "identity", "tenant", "authorization", "audit",
      "business-object", "workflow", "print");

  private ObjectGovernanceRules() {}

  /**
   * 业务对象在目录与配置中的治理层级。
   * <ul>
   *   <li>{@link #SYSTEM_RESOURCE}：平台基础设施、治理元对象与专业能力引擎自身，仅在目录查看与管控，禁止授权给租户配置。</li>
   *   <li>{@link #BASIC_BUSINESS_OBJECT}：租户业务领域对象，但尚未声明审批、打印、编码或受控编排能力，仅在目录可见。</li>
   *   <li>{@link #CONFIGURABLE_BUSINESS_OBJECT}：租户业务领域对象且具备至少一项租户可装配能力，允许开放给租户业务配置。</li>
   * </ul>
   */
  public enum GovernanceTier {
    SYSTEM_RESOURCE,
    BASIC_BUSINESS_OBJECT,
    CONFIGURABLE_BUSINESS_OBJECT
  }

  /**
   * 基于唯一 Provider 的声明推导对象治理层级。
   *
   * @param provider 唯一业务对象提供者，不能为 null
   * @return 推导得到的治理层级；对象后续新增能力声明后自动晋升，无需人工维护名单
   */
  public static GovernanceTier tier(Provider provider) {
    var descriptor = provider.descriptor();
    if (isSystemResource(descriptor)) return GovernanceTier.SYSTEM_RESOURCE;
    if (hasTenantConfigurableCapability(provider)) return GovernanceTier.CONFIGURABLE_BUSINESS_OBJECT;
    return GovernanceTier.BASIC_BUSINESS_OBJECT;
  }

  /**
   * 判断对象是否允许在平台目录中授权开放给租户业务配置（仅 L3 可配置业务对象允许）。
   *
   * @param provider 唯一业务对象提供者
   * @return true 表示允许租户配置开放与展示
   */
  public static boolean tenantConfigurable(Provider provider) {
    return tier(provider) == GovernanceTier.CONFIGURABLE_BUSINESS_OBJECT;
  }

  /**
   * 判断对象是否属于平台底座或专业引擎系统资源（L1）。
   * <p>判定依据：
   * 1. 对象分类为 {@link Category#SYSTEM}；
   * 2. 声明了 {@link DataAccess} 但不包含 {@code TENANT} 管理域（纯平台域）；
   * 3. 归属平台基础设施或专业能力引擎模块；
   * 4. 归属 {@code configuration} 模块且分类不是 {@link Category#MASTER_DATA}（即平台治理/附件/调度/元配置资源）。
   *
   * @param descriptor 对象唯一声明
   * @return true 表示系统或引擎资源，禁止授权给租户配置
   */
  public static boolean isSystemResource(Descriptor descriptor) {
    if (descriptor.category() == Category.SYSTEM) return true;
    var access = descriptor.dataAccess();
    if (access != null && access.domains().stream().noneMatch(domain -> domain.accessDomain() == AccessDomain.TENANT)) {
      return true;
    }
    String module = descriptor.module();
    if (module != null && PLATFORM_AND_ENGINE_MODULES.contains(module)) return true;
    return "configuration".equals(module) && descriptor.category() != Category.MASTER_DATA;
  }

  /**
   * 推导业务对象声明的租户可装配能力编码列表（稳定顺序，不含数据权限等通用治理项）。
   * <p>依次识别审批流程（WORKFLOW）、打印输出（PRINT）、直接动作绑定（BUSINESS）、
   * 编码规则（CODING）、主档同步创建（CREATION）与跨对象协作链接（LINK），作为对象分层与列表展示的唯一来源。
   *
   * @param provider 唯一业务对象提供者
   * @return 不可变的租户可装配能力编码列表；空列表表示尚无租户可配置能力
   */
  public static List<String> configurableCapabilities(Provider provider) {
    var descriptor = provider.descriptor();
    var capabilities = new LinkedHashSet<String>();
    var commands = BusinessObjectCapabilities.commandOperations(provider);
    for (var op : descriptor.operations()) {
      if (!requiresBinding(op, commands)) continue;
      var services = op.supportedServiceTypes();
      if (services.contains(InteractionContract.Service.WORKFLOW)) capabilities.add("WORKFLOW");
      if (services.contains(InteractionContract.Service.PRINT)) capabilities.add("PRINT");
      if (services.contains(InteractionContract.Service.BUSINESS)) capabilities.add("BUSINESS");
    }
    if (!descriptor.codingFields().isEmpty()) capabilities.add("CODING");
    if (BusinessObjectCapabilities.creationPort(provider).isPresent()) capabilities.add("CREATION");
    if (BusinessObjectCapabilities.recordLink(provider).isPresent()) capabilities.add("LINK");
    return List.copyOf(capabilities);
  }

  /**
   * 判断业务对象是否声明了至少一项租户侧可装配能力。
   * <p>涵盖用户可绑定公共能力（审批流、打印或显式业务模式，排除类型化直达命令）、编码字段、
   * 主档同步创建端口或受控跨对象协作链接。
   *
   * @param provider 唯一业务对象提供者
   * @return true 表示具备真实租户可配置项
   */
  public static boolean hasTenantConfigurableCapability(Provider provider) {
    return !configurableCapabilities(provider).isEmpty();
  }

  /**
   * 判断单个操作是否需要租户发布绑定（类型化命令优先，空能力为专用 API，非用户触发不接受页面绑定）。
   *
   * @param operation 唯一 Provider 中的原始操作
   * @param commands 与执行分派共用的类型化命令集合
   * @return true 表示必须检查租户发布绑定
   */
  public static boolean requiresBinding(Operation operation, Set<String> commands) {
    return !commands.contains(operation.operationCode())
        && operation.interaction().trigger() == InteractionContract.Trigger.USER_ACTION
        && !operation.supportedServices().isEmpty();
  }
}
