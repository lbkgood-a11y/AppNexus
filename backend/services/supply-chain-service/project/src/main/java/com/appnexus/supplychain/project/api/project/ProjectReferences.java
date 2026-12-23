package com.appnexus.supplychain.project.api.project;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 已生效业务项目的引用查询与下游合同保存复核契约，独立执行 {@code reference} 权限与行范围。 */
public interface ProjectReferences {
    /** 引用查询 HTTP 路径。 */
    String PATH = "/api/trade-project-references";
    /** 引用权限编码。 */
    String PERMISSION = ReadTradeProjectsUseCase.RESOURCE + ":reference";

    /**
     * 引用筛选条件。
     *
     * @param side 必填业务侧：PURCHASE 或 SALES（为空时仅查项目头）
     * @param projectKind 可选项目形态过滤
     * @param companyId 可选法人组织过滤
     * @param businessDate 必填业务日期，须落入项目有效期或终止日前
     * @param keyword 可选项目号/名称片段
     * @param page 页码，从 1 开始
     * @param pageSize 每页条数，1–200
     */
    record ReferenceQuery(String side, String projectKind, UUID companyId, LocalDate businessDate,
                          String keyword, int page, int pageSize) {
        /** @return 本页起始偏移 */
        public long offset() {
            return (long) (page - 1) * pageSize;
        }
    }

    /** @param rows 当前页项目摘要 @param total 授权总数 */
    record Page(List<Map<String, Object>> rows, long total) {
    }

    /** @param project 项目摘要及确认版本 @param lines 对应业务侧授权明细行（含 lineKey） */
    record Selection(Map<String, Object> project, List<Map<String, Object>> lines) {
    }

    /** @param context 可信租户成员 @param query 筛选条件 @return 授权分页结果 */
    Page effective(VerifiedTenantContext context, ReferenceQuery query);

    /**
     * 下游合同保存事务内复核项目及可选明细行的有效性与版本一致性。
     *
     * @param context 可信租户成员
     * @param projectId 所选项目 UUID
     * @param expectedRevisionNo 选择时的正整数生效版本号
     * @param lineKey 可选稳定明细标识
     * @param query 与选择一致的筛选条件
     * @return 已复核的项目摘要及业务侧明细
     */
    Selection require(VerifiedTenantContext context, UUID projectId, int expectedRevisionNo,
                      UUID lineKey, ReferenceQuery query);
}
