package com.appnexus.supplychain.project.api.project;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectData.ProjectDraft;
import java.time.LocalDate;
import java.util.UUID;

/** 供应链业务项目写入口，承接草稿增删改、采购明细复制、审批提交、变更、终止及完结重开。 */
public interface TradeProjectManagement {
    String CREATE_PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":create";
    String UPDATE_PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":update";
    String DELETE_PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":delete";
    String SUBMIT_PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":submit";
    String CHANGE_PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":change";
    String TERMINATE_PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":terminate";
    String COMPLETE_PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":complete";

    /** @param context 可信租户成员 @param draft 项目草稿 @return 新建项目 UUID */
    UUID create(VerifiedTenantContext context, ProjectDraft draft);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 @param draft 替换后的草稿 */
    void update(VerifiedTenantContext context, UUID id, long version, ProjectDraft draft);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 */
    void delete(VerifiedTenantContext context, UUID id, long version);

    /**
     * 将工作修订中的采购明细复制到销售明细并建立 {@code linkedPurLineKey} 关联。
     * 仅草稿态且非审批中可执行；若需指定默认销售类别，传入 {@code saleCategory}（为空时外贸采购映射 SALE120，其他映射 SALE110）。
     *
     * @param context 可信租户成员
     * @param id 项目 UUID
     * @param version 乐观锁版本
     * @param saleCategory 可选目标销售明细类别 SALE110 或 SALE120
     * @param replaceExisting 是否替换已有销售明细
     * @return 本次复制新增的销售明细条数
     */
    int copyPurLines(VerifiedTenantContext context, UUID id, long version, String saleCategory, boolean replaceExisting);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 @param requestId 命令幂等键 */
    void submit(VerifiedTenantContext context, UUID id, long version, UUID requestId);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 @return 新变更草稿修订 UUID */
    UUID change(VerifiedTenantContext context, UUID id, long version);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 */
    void discardChange(VerifiedTenantContext context, UUID id, long version);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 @param requestId 命令幂等键 */
    void submitChange(VerifiedTenantContext context, UUID id, long version, UUID requestId);

    /**
     * 提交终止审批。终止日期须介于租户业务当日与当前生效修订失效日之间（含两端）。
     *
     * @param context 可信租户成员
     * @param id 项目 UUID
     * @param version 乐观锁版本
     * @param terminationDate 申请终止日期
     * @param reason 终止原因，必填，最多 500 字符
     * @param requestId 命令幂等键
     */
    void terminate(VerifiedTenantContext context, UUID id, long version, LocalDate terminationDate,
                   String reason, UUID requestId);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 */
    void complete(VerifiedTenantContext context, UUID id, long version);

    /** @param context 可信租户成员 @param id 项目 UUID @param version 乐观锁版本 */
    void reopen(VerifiedTenantContext context, UUID id, long version);
}
