package com.appnexus.supplychain.agreement.bootstrap;

import com.appnexus.contracts.businessobject.BusinessObjectExecution;
import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames;
import com.appnexus.platform.authorization.AccessPlanning;
import com.appnexus.platform.authorization.RowAccessControl;
import com.appnexus.platform.authorization.ScopedWriteGate;
import com.appnexus.platform.configuration.DictionaryManagement;
import com.appnexus.platform.configuration.TenantParameters;
import com.appnexus.platform.tenant.TenantAccess;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.AgreementExpiryScheduler;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.MasterDataAgreementNames;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.MasterDataAgreementOrganizationAdapter;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.MasterDataAgreementReferenceAdapter;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.PlatformDictionaryChecks;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.SupplyAgreementDeclaration;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.TenantParameterCurrencyAdapter;
import com.appnexus.supplychain.agreement.adapter.integration.agreement.TenantParameterTimeZoneAdapter;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementApprovalMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementDraftDeletionMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementDraftWriteMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementExpiryMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementLifecycleMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementQueryMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementReferenceMapper;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.MyBatisAgreementApprovalStore;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.MyBatisAgreementDraftDeletion;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.MyBatisAgreementDraftWriter;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.MyBatisAgreementExpiryStore;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.MyBatisAgreementLifecycle;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.MyBatisAgreementQueries;
import com.appnexus.supplychain.agreement.adapter.persistence.agreement.MyBatisAgreementReferenceQueries;
import com.appnexus.supplychain.agreement.adapter.web.agreement.SupplyAgreementController;
import com.appnexus.supplychain.agreement.api.agreement.AgreementManagement;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences;
import com.appnexus.supplychain.agreement.api.agreement.ExpireAgreementsUseCase;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase;
import com.appnexus.supplychain.agreement.application.agreement.AgreementApprovalRuntime;
import com.appnexus.supplychain.agreement.application.agreement.AgreementApprovalStore;
import com.appnexus.supplychain.agreement.application.agreement.AgreementBusinessClock;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDictionaryChecks;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDraftDeletion;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDraftPreparation;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDraftWriter;
import com.appnexus.supplychain.agreement.application.agreement.AgreementExpiryStore;
import com.appnexus.supplychain.agreement.application.agreement.AgreementLifecycle;
import com.appnexus.supplychain.agreement.application.agreement.AgreementManagementService;
import com.appnexus.supplychain.agreement.application.agreement.AgreementQueries;
import com.appnexus.supplychain.agreement.application.agreement.AgreementReferenceQueries;
import com.appnexus.supplychain.agreement.application.agreement.AgreementReferenceService;
import com.appnexus.supplychain.agreement.application.agreement.AgreementSubmissionValidator;
import com.appnexus.supplychain.agreement.application.agreement.ExpireAgreementsService;
import com.appnexus.supplychain.agreement.application.agreement.ReadAgreementsService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;

/** 单体部署的供应链协议装配入口，连接查询、对象声明、生命周期命令及适配器。 */
@Configuration(proxyBeanMethods = false)
@Import(SupplyAgreementController.class)
public class SupplyChainAgreementConfiguration {
    /**
     * 三类协议管理页共享的对象声明。运行端口延迟解析，避免声明与流程引擎互相依赖。
     * @param runtime 审批运行端口
     * @return 唯一对象声明
     */
    @Bean
    SupplyAgreementDeclaration supplyAgreementDeclaration(ObjectProvider<AgreementApprovalRuntime> runtime,
                                                          ObjectProvider<ReadAgreementsUseCase> agreements,
                                                          ObjectProvider<TenantAccess> tenants) {
        return new SupplyAgreementDeclaration(runtime::getObject, agreements::getIfAvailable, tenants::getIfAvailable);
    }

    /** @return 同时注册为数据权限真实执行器的持久化查询 */
    @Bean
    MyBatisAgreementQueries agreementQueries(AgreementQueryMapper mapper, RowAccessControl access) {
        return new MyBatisAgreementQueries(mapper, access);
    }

    /** @return 同事务持锁、校验和移除草稿的存储适配器 */
    @Bean
    AgreementDraftDeletion agreementDraftDeletion(AgreementDraftDeletionMapper mapper, RowAccessControl access, ScopedWriteGate gate) {
        return new MyBatisAgreementDraftDeletion(mapper, access, gate);
    }

    /** @return 同事务锁定、校验并写入协议草稿的存储适配器 */
    @Bean
    AgreementDraftWriter agreementDraftWriter(AgreementDraftWriteMapper mapper, RowAccessControl access,
            ScopedWriteGate gate) {
        return new MyBatisAgreementDraftWriter(mapper, access, gate);
    }

    /** @return 同事务完成提交、变更、放弃变更和终止的存储适配器 */
    @Bean
    AgreementLifecycle agreementLifecycle(AgreementLifecycleMapper mapper, RowAccessControl access,
            ScopedWriteGate gate) {
        return new MyBatisAgreementLifecycle(mapper, access, gate);
    }

    /** @return 公共审批桥接使用的冻结记录读取与终态回写 */
    @Bean
    AgreementApprovalStore agreementApprovalStore(AgreementApprovalMapper mapper) {
        return new MyBatisAgreementApprovalStore(mapper);
    }

    /** @return 按租户业务时区计算协议业务当日 */
    @Bean
    AgreementBusinessClock agreementBusinessClock(TenantParameters parameters) {
        return new TenantParameterTimeZoneAdapter(parameters);
    }

    /** @return 提交审批前的字典值启用状态校验 */
    @Bean
    AgreementDictionaryChecks agreementDictionaryChecks(DictionaryManagement dictionaries) {
        return new PlatformDictionaryChecks(dictionaries);
    }

    /** @return 只服务公共审批桥接的对象运行端口 */
    @Bean
    AgreementApprovalRuntime agreementApprovalRuntime(ScopedWriteGate gate, AgreementApprovalStore store,
            AgreementBusinessClock clock) {
        return new AgreementApprovalRuntime(gate, store, clock);
    }

    /**
     * 协议管理命令，含草稿写入、提交审批、变更和终止。
     * @param planning 统一访问计划 @param writer 草稿写入端口 @param deletion 草稿删除端口
     * @param names 主数据授权批量引用 @param organizations 法人组织公开契约 @param personnel 人员归属公开契约
     * @param parameters 租户参数 @param lifecycle 生命周期端口 @param validator 提交复核
     * @param clock 租户业务日期 @param dictionaries 字典值校验
     * @param execution 延迟解析的公共对象执行入口
     * @return 协议管理命令
     */
    @Bean
    AgreementManagement agreementManagement(AccessPlanning planning, AgreementDraftWriter writer,
            AgreementDraftDeletion deletion, MasterDataReferenceNames names,
            ObjectProvider<com.appnexus.masterdata.api.accountinggroup.AccountingGroupReferences> accountingGroups,
            com.appnexus.masterdata.organization.LegalEntityDirectory organizations,
            com.appnexus.masterdata.organization.PersonnelDirectory personnel,
            TenantParameters parameters, AgreementLifecycle lifecycle, AgreementBusinessClock clock,
            AgreementDictionaryChecks dictionaries, ObjectProvider<BusinessObjectExecution> execution) {
        var references = new MasterDataAgreementReferenceAdapter(names, accountingGroups.getIfAvailable());
        var checks = new MasterDataAgreementOrganizationAdapter(organizations, personnel);
        return new AgreementManagementService(planning, writer, deletion,
                new AgreementDraftPreparation(references, checks, new TenantParameterCurrencyAdapter(parameters)),
                lifecycle, new AgreementSubmissionValidator(references, checks, dictionaries), clock,
                execution::getObject);
    }

    /** @return 消费公共行范围的协议引用查询 */
    @Bean
    AgreementReferenceQueries agreementReferenceQueries(AgreementReferenceMapper mapper, RowAccessControl access) {
        return new MyBatisAgreementReferenceQueries(mapper, access);
    }

    /** @return 下游与 HTTP 共用的引用服务 */
    @Bean
    AgreementReferences agreementReferences(AccessPlanning planning, AgreementReferenceQueries queries) {
        return new AgreementReferenceService(planning, queries);
    }

    /** @return 经过权威读取准入的协议查询用例 */
    @Bean
    ReadAgreementsUseCase readAgreements(AccessPlanning planning, AgreementQueries queries, MasterDataReferenceNames names) {
        return new ReadAgreementsService(planning, queries, new MasterDataAgreementNames(names));
    }

    /** @return 每批独立短事务锁定并推进到期协议的存储适配器 */
    @Bean
    AgreementExpiryStore agreementExpiryStore(AgreementExpiryMapper mapper, ScopedWriteGate gate,
                                              PlatformTransactionManager transactionManager) {
        return new MyBatisAgreementExpiryStore(mapper, gate, transactionManager);
    }

    /** @return 按各租户业务时区流转已过失效日协议的公开用例 */
    @Bean
    ExpireAgreementsUseCase expireAgreements(ScheduledOperations scheduled, AgreementBusinessClock clock,
                                             AgreementExpiryStore store) {
        return new ExpireAgreementsService(scheduled, clock, store);
    }

    /**
     * @param useCase 协议到期扫描公开用例
     * @param enabled 是否启用自动定时触发，默认 true
     * @return 协议到期进程内调度入口
     */
    @Bean
    AgreementExpiryScheduler agreementExpiryScheduler(
            ExpireAgreementsUseCase useCase,
            @Value("${appnexus.supply-chain.agreement.expiry-enabled:true}") boolean enabled) {
        return new AgreementExpiryScheduler(useCase, enabled);
    }
}
