package com.appnexus.supplychain.project.api.project;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 供应链业务项目受控查询入口，提供分页列表、详情、历史修订及审批轮次查询。 */
public interface ReadTradeProjectsUseCase {
    /** 主资源标识，用于统一数据权限策略与范围编译。 */
    String RESOURCE = "supplychain.project";
    /** 查询权限编码。 */
    String LIST_PERMISSION = RESOURCE + ":list";
    /** HTTP 根路径。 */
    String PATH = "/api/trade-projects";

    /**
     * 列表筛选条件。页码从 1 开始，页容量 1–200。
     *
     * @param projectKind 可选项目形态 SALE_FOR_BUY 或 BUY_FOR_SALE
     * @param status 可选项目状态
     * @param pendingAction 可选待处理审批用途
     * @param tradeType 可选贸易类型字典值
     * @param companyId 可选法人组织 UUID
     * @param keyword 可选项目编号/名称片段
     * @param effectiveFrom 可选生效日期下限
     * @param effectiveTo 可选生效日期上限
     * @param page 页码，从 1 开始
     * @param pageSize 页容量，1–200
     * @param sort 排序字段（updatedAt 或 projectNo）
     */
    record Filter(String projectKind, String status, String pendingAction, String tradeType,
                  UUID companyId, String keyword, LocalDate effectiveFrom, LocalDate effectiveTo,
                  int page, int pageSize, String sort) {
        /** @return 数据库分页偏移，使用 long 防止溢出 */
        public long offset() {
            return ((long) page - 1) * pageSize;
        }
    }

    /** 同租户、同条件、同授权范围的分页结果。 */
    record Page(List<Map<String, Object>> rows, long total) {
    }

    /** 单个修订快照，含头信息与双侧采销明细。 */
    record Revision(Map<String, Object> header,
                    List<Map<String, Object>> purLines,
                    List<Map<String, Object>> saleLines) {
    }

    /** 项目头概要以及当前生效修订和工作修订（如存在）。 */
    record Detail(Map<String, Object> header, Revision current, Revision working) {
    }

    /** @param context 可信租户成员 @param filter 分页及业务筛选条件 @return 授权列表及总数 */
    Page list(VerifiedTenantContext context, Filter filter);

    /** @param context 可信租户成员 @param id 项目 UUID @return 授权详情快照 */
    Detail detail(VerifiedTenantContext context, UUID id);

    /** @param context 可信租户成员 @param id 项目 UUID @return 已生效及封存的历史修订摘要 */
    List<Map<String, Object>> revisions(VerifiedTenantContext context, UUID id);

    /** @param context 可信租户成员 @param id 项目 UUID @param revisionNo 正整数修订版本号 @return 修订快照 */
    Revision revision(VerifiedTenantContext context, UUID id, int revisionNo);

    /** @param context 可信租户成员 @param id 项目 UUID @return 项目审批轮次历史 */
    List<Map<String, Object>> approvals(VerifiedTenantContext context, UUID id);
}
