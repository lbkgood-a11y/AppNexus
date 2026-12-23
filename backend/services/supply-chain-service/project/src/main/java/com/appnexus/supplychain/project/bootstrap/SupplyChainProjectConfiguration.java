package com.appnexus.supplychain.project.bootstrap;

import com.appnexus.contracts.businessobject.BusinessObjectExecution;
import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.masterdata.api.accountinggroup.AccountingGroupReferences;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.masterdata.organization.LegalEntityDirectory;
import com.appnexus.masterdata.organization.PersonnelDirectory;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.configuration.DictionaryManagement;
import com.appnexus.platform.configuration.TenantParameters;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.supplychain.project.adapter.integration.project.ExpireProjectsScheduler;
import com.appnexus.supplychain.project.adapter.integration.project.MasterDataProjectNames;
import com.appnexus.supplychain.project.adapter.integration.project.MasterDataProjectOrganizationAdapter;
import com.appnexus.supplychain.project.adapter.integration.project.MasterDataProjectReferenceAdapter;
import com.appnexus.supplychain.project.adapter.integration.project.PlatformProjectDictionaryChecks;
import com.appnexus.supplychain.project.adapter.integration.project.TenantParameterProjectTimeZoneAdapter;
import com.appnexus.supplychain.project.adapter.integration.project.TradeProjectDeclaration;
import com.appnexus.supplychain.project.adapter.persistence.project.MyBatisProjectApprovalStore;
import com.appnexus.supplychain.project.adapter.persistence.project.MyBatisProjectDraftWriter;
import com.appnexus.supplychain.project.adapter.persistence.project.MyBatisProjectExpiryStore;
import com.appnexus.supplychain.project.adapter.persistence.project.MyBatisProjectLifecycle;
import com.appnexus.supplychain.project.adapter.persistence.project.MyBatisProjectQueries;
import com.appnexus.supplychain.project.adapter.persistence.project.MyBatisProjectReferenceQueries;
import com.appnexus.supplychain.project.adapter.persistence.project.ProjectApprovalMapper;
import com.appnexus.supplychain.project.adapter.persistence.project.ProjectDraftWriteMapper;
import com.appnexus.supplychain.project.adapter.persistence.project.ProjectExpiryMapper;
import com.appnexus.supplychain.project.adapter.persistence.project.ProjectLifecycleMapper;
import com.appnexus.supplychain.project.adapter.persistence.project.ProjectQueryMapper;
import com.appnexus.supplychain.project.adapter.persistence.project.ProjectReferenceMapper;
import com.appnexus.supplychain.project.adapter.web.project.TradeProjectController;
import com.appnexus.supplychain.project.api.project.ExpireProjectsUseCase;
import com.appnexus.supplychain.project.api.project.ProjectReferences;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase;
import com.appnexus.supplychain.project.api.project.TradeProjectManagement;
import com.appnexus.supplychain.project.application.project.ExpireProjectsService;
import com.appnexus.supplychain.project.application.project.ProjectApprovalStore;
import com.appnexus.supplychain.project.application.project.ProjectBusinessClock;
import com.appnexus.supplychain.project.application.project.ProjectDictionaryChecks;
import com.appnexus.supplychain.project.application.project.ProjectDraftPreparation;
import com.appnexus.supplychain.project.application.project.ProjectDraftWriter;
import com.appnexus.supplychain.project.application.project.ProjectExpiryStore;
import com.appnexus.supplychain.project.application.project.ProjectLifecycle;
import com.appnexus.supplychain.project.application.project.ProjectQueries;
import com.appnexus.supplychain.project.application.project.ProjectReferenceQueries;
import com.appnexus.supplychain.project.application.project.ProjectReferenceService;
import com.appnexus.supplychain.project.application.project.ProjectSubmissionValidator;
import com.appnexus.supplychain.project.application.project.ReadTradeProjectsService;
import com.appnexus.supplychain.project.application.project.TradeProjectApprovalRuntime;
import com.appnexus.supplychain.project.application.project.TradeProjectCommandService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;

/** 单体部署的供应链业务项目子域装配入口。 */
@Configuration(proxyBeanMethods = false)
@Import(TradeProjectController.class)
public class SupplyChainProjectConfiguration {
    /** 唯一业务对象声明（含 ObjectFieldRoutes.Provider）。 */
    @Bean
    TradeProjectDeclaration tradeProjectDeclaration(ObjectProvider<TradeProjectApprovalRuntime> runtime,
                                                    ObjectProvider<ReadTradeProjectsUseCase> reader,
                                                    ObjectProvider<TenantAccess> tenants) {
        return new TradeProjectDeclaration(runtime::getObject, reader::getIfAvailable, tenants::getIfAvailable);
    }

    /** 持久化查询与统一数据权限执行器。 */
    @Bean
    MyBatisProjectQueries projectQueries(ProjectQueryMapper mapper, RowAccessControl access) {
        return new MyBatisProjectQueries(mapper, access);
    }

    /** 草稿写入与采购复制到销售适配器。 */
    @Bean
    ProjectDraftWriter projectDraftWriter(ProjectDraftWriteMapper mapper, RowAccessControl access, ScopedWriteGate gate) {
        return new MyBatisProjectDraftWriter(mapper, access, gate);
    }

    /** 生命周期与审批发起适配器。 */
    @Bean
    ProjectLifecycle projectLifecycle(ProjectLifecycleMapper mapper, RowAccessControl access, ScopedWriteGate gate) {
        return new MyBatisProjectLifecycle(mapper, access, gate);
    }

    /** 审批冻结读取与终态幂等回写适配器。 */
    @Bean
    ProjectApprovalStore projectApprovalStore(ProjectApprovalMapper mapper) {
        return new MyBatisProjectApprovalStore(mapper);
    }

    /** 租户业务时钟适配器。 */
    @Bean
    ProjectBusinessClock projectBusinessClock(TenantParameters parameters) {
        return new TenantParameterProjectTimeZoneAdapter(parameters);
    }

    /** 平台字典校验适配器。 */
    @Bean
    ProjectDictionaryChecks projectDictionaryChecks(DictionaryManagement dictionaries) {
        return new PlatformProjectDictionaryChecks(dictionaries);
    }

    /** 审批运行端口（仅服务公共审批桥接）。 */
    @Bean
    TradeProjectApprovalRuntime tradeProjectApprovalRuntime(ScopedWriteGate gate, ProjectApprovalStore store,
                                                            ProjectBusinessClock clock) {
        return new TradeProjectApprovalRuntime(gate, store, clock);
    }

    /** 业务项目写命令用例。 */
    @Bean
    TradeProjectManagement tradeProjectManagement(AccessPlanning planning, ProjectDraftWriter writer,
                                                  MasterDataReferenceNames names,
                                                  ObjectProvider<AccountingGroupReferences> accountingGroups,
                                                  LegalEntityDirectory organizations,
                                                  PersonnelDirectory personnel,
                                                  ProjectLifecycle lifecycle, ProjectBusinessClock clock,
                                                  ProjectDictionaryChecks dictionaries,
                                                  ObjectProvider<BusinessObjectExecution> execution) {
        var refs = new MasterDataProjectReferenceAdapter(names, accountingGroups.getIfAvailable());
        var orgChecks = new MasterDataProjectOrganizationAdapter(organizations, personnel);
        var preparation = new ProjectDraftPreparation(orgChecks, refs, dictionaries);
        return new TradeProjectCommandService(planning, writer, preparation, lifecycle,
                new ProjectSubmissionValidator(), clock, execution::getObject);
    }

    /** 已生效项目引用查询持久化适配器。 */
    @Bean
    ProjectReferenceQueries projectReferenceQueries(ProjectReferenceMapper mapper, RowAccessControl access) {
        return new MyBatisProjectReferenceQueries(mapper, access);
    }

    /** 对外公开的已生效项目引用服务。 */
    @Bean
    ProjectReferences projectReferences(AccessPlanning planning, ProjectReferenceQueries queries,
                                        MasterDataReferenceNames names) {
        return new ProjectReferenceService(planning, queries, new MasterDataProjectNames(names));
    }

    /** 业务项目受控查询用例。 */
    @Bean
    ReadTradeProjectsUseCase readTradeProjectsUseCase(AccessPlanning planning, ProjectQueries queries,
                                                      MasterDataReferenceNames names) {
        return new ReadTradeProjectsService(planning, queries, new MasterDataProjectNames(names));
    }

    /** 自动到期扫描存储适配器。 */
    @Bean
    ProjectExpiryStore projectExpiryStore(ProjectExpiryMapper mapper, ScopedWriteGate gate,
                                          PlatformTransactionManager transactionManager) {
        return new MyBatisProjectExpiryStore(mapper, gate, transactionManager);
    }

    /** 自动到期扫描公开用例。 */
    @Bean
    ExpireProjectsUseCase expireProjectsUseCase(ProjectExpiryStore store, ProjectBusinessClock clock,
                                                ScheduledOperations scheduledOperations) {
        return new ExpireProjectsService(store, clock, scheduledOperations);
    }

    /** 自动到期进程内定时触发器。 */
    @Bean
    ExpireProjectsScheduler expireProjectsScheduler(
            ExpireProjectsUseCase useCase,
            @Value("${appnexus.supply-chain.project.expiry-enabled:true}") boolean enabled) {
        return new ExpireProjectsScheduler(useCase, enabled);
    }
}
