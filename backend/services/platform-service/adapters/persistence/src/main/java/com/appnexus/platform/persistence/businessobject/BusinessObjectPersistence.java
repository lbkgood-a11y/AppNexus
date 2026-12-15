package com.appnexus.platform.persistence.businessobject;

import com.appnexus.platform.businessobject.*;
import com.appnexus.contracts.businessobject.*;
import com.appnexus.contracts.workflow.WorkflowDefinitionCatalog;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.transaction.PlatformTransactionManager;

/** 对象能力的持久化装配入口；生产与数据库测试共用，返回值仅为公开用例。 */
public final class BusinessObjectPersistence {
  private BusinessObjectPersistence() {}
  /**
   * 组装真实配置存储及事务；不承担业务决策。
   * @param mapper 对象配置固定 Mapper，必须与 manager 共用数据源
   * @param manager REQUIRED 事务管理器，配置、审计及解析共同回滚
   * @param platform 可信主体和实时授权端口
   * @param workflows 延迟流程目录，关闭时允许 null
   * @param providers 唯一对象声明集合
   * @return 配置公开用例；默认未装配打印能力
   */
  public static BusinessObjectManagement create(com.appnexus.platform.persistence.businessobject.configuration.ConfigurationMapper mapper, PlatformTransactionManager manager,
      BusinessObjectPlatform platform, Supplier<WorkflowDefinitionCatalog> workflows, List<BusinessObjects.Provider> providers) {
    return create(mapper,manager,platform,workflows,providers,()->null);
  }
  /**
   * 组装配置用例与可选打印目录，打印能力关闭不影响直接业务操作。
   * @param mapper 与事务共用 SqlSession 的配置 Mapper
   * @param manager REQUIRED 事务管理器，异常整笔回滚
   * @param platform 可信主体及实时授权端口
   * @param workflows 延迟流程目录，关闭时允许 null
   * @param providers 唯一业务对象声明
   * @param printing 延迟打印公开能力，关闭时允许 null
   * @return 配置公开用例
   */
  public static BusinessObjectManagement create(com.appnexus.platform.persistence.businessobject.configuration.ConfigurationMapper mapper, PlatformTransactionManager manager,
      BusinessObjectPlatform platform, Supplier<WorkflowDefinitionCatalog> workflows, List<BusinessObjects.Provider> providers,
      Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing) {
    return create(mapper,manager,platform,workflows,providers,printing,null);
  }
  /** 生产环境额外注入事务内配置读写许可。 */
  public static BusinessObjectManagement create(com.appnexus.platform.persistence.businessobject.configuration.ConfigurationMapper mapper, PlatformTransactionManager manager,
      BusinessObjectPlatform platform, Supplier<WorkflowDefinitionCatalog> workflows, List<BusinessObjects.Provider> providers,
      Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing, com.appnexus.platform.authorization.ScopedWriteGate gate) {
    return create(mapper,manager,platform,workflows,providers,printing,gate,null,null);
  }
  /** 生产组合应用注入共享可靠事件及调度操作校验，所有目标仍执行原业务鉴权。 */
  public static BusinessObjectManagement create(com.appnexus.platform.persistence.businessobject.configuration.ConfigurationMapper mapper,
      PlatformTransactionManager manager,BusinessObjectPlatform platform,Supplier<WorkflowDefinitionCatalog> workflows,
      List<BusinessObjects.Provider> providers,Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing,
      com.appnexus.platform.authorization.ScopedWriteGate gate,
      Supplier<com.appnexus.contracts.data.TransactionalBusinessEvents> events,BusinessObjects.ScheduledOperations scheduled){
    return create(mapper,null,manager,platform,workflows,providers,printing,gate,events,scheduled);
  }
  /** 生产组合应用同时注入只读编码器汇总 Mapper，供租户业务配置工作台列表展示各对象编码配置概况。 */
  public static BusinessObjectManagement create(com.appnexus.platform.persistence.businessobject.configuration.ConfigurationMapper mapper,
      com.appnexus.platform.persistence.businessobject.coding.CodingMapper codingMapper,
      PlatformTransactionManager manager,BusinessObjectPlatform platform,Supplier<WorkflowDefinitionCatalog> workflows,
      List<BusinessObjects.Provider> providers,Supplier<com.appnexus.contracts.printing.BusinessPrinting> printing,
      com.appnexus.platform.authorization.ScopedWriteGate gate,
      Supplier<com.appnexus.contracts.data.TransactionalBusinessEvents> events,BusinessObjects.ScheduledOperations scheduled){
    java.util.function.Function<String, java.util.Map<String, java.util.Map<String, Integer>>> encoderSummaries =
        codingMapper == null ? null : tenant -> {
          var summaries = new java.util.LinkedHashMap<String, java.util.Map<String, Integer>>();
          for (var row : codingMapper.encoderSummaries(tenant)) {
            if (row.get("objectType") instanceof String type) {
              int total = row.get("totalCount") instanceof Number n ? n.intValue() : 0;
              int enabled = row.get("enabledCount") instanceof Number n ? n.intValue() : 0;
              summaries.put(type, java.util.Map.of("total", total, "enabled", enabled));
            }
          }
          return java.util.Map.copyOf(summaries);
        };
    return BusinessObjectUseCases.configuration(new com.appnexus.platform.persistence.businessobject.configuration.MyBatisConfigurationStore(mapper,gate,events,scheduled,encoderSummaries),
        new com.appnexus.platform.persistence.businessobject.configuration.SpringConfigurationTransaction(manager),
        new com.appnexus.platform.persistence.businessobject.configuration.JacksonConfigurationCodec(),platform,workflows,providers,printing);
  }
  /**
   * 组装编码存储及公开用例，流水与回执保持同事务。
   * @param mapper 与事务共用数据源的固定编码 Mapper
   * @param manager REQUIRED 事务管理器
   * @param platform 可信主体及授权端口
   * @param providers 唯一对象声明
   * @param objects 对象配置公开用例，复核原准入
   * @return 编码公开用例
   */
  public static CodingManagement coding(com.appnexus.platform.persistence.businessobject.coding.CodingMapper mapper, PlatformTransactionManager manager,
      BusinessObjectPlatform platform, List<BusinessObjects.Provider> providers, BusinessObjectManagement objects) {
    return BusinessObjectUseCases.coding(new com.appnexus.platform.persistence.businessobject.coding.MyBatisCodingStore(mapper,manager),platform,providers,objects);
  }
}
