package com.appnexus.supplychain.agreement.api.agreement;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 已生效协议的查询与下游保存复核契约，所有调用均执行独立的引用操作授权。 */
public interface AgreementReferences {
    String PATH = "/api/supply-agreement-references";
    String PERMISSION = "supplychain.agreement:reference";

    /**
     * 引用筛选条件。
     * @param side 必填业务侧，取 PURCHASE 或 SALES
     * @param partnerId 必填该侧供应商或客户标识
     * @param agreementType 可选协议类型，取 PURCHASE、SALES 或 TRIPARTITE
     * @param counterpartyId 可选独立协议方过滤条件
     * @param companyId 可选协议法人组织过滤条件
     * @param businessDate 必填业务日期，由下游用例按单据业务日期传入
     * @param keyword 可选协议号或对方协议号片段，最多 100 字符
     * @param page 从 1 开始的页码
     * @param pageSize 每页条数，范围 1–200
     */
    record ReferenceQuery(String side, UUID partnerId, String agreementType, UUID counterpartyId,
                          UUID companyId, LocalDate businessDate, String keyword, int page, int pageSize) {
        /** @return 本页起始偏移，单位为条 */
        public long offset() { return (long) (page - 1) * pageSize; }
    }

    /** @param rows 当前页协议摘要 @param total 同一条件下的授权总数 */
    record Page(List<Map<String, Object>> rows, long total) {}

    /**
     * @param agreement 当前协议摘要，包含服务端确认的 revisionNo
     * @param lines 当前业务侧授权明细，价格字段统一为 unitPrice 和 taxRate
     */
    record Selection(Map<String, Object> agreement, List<Map<String, Object>> lines) {}

    /** @param context 可信租户成员 @param query 引用条件 @return 授权分页结果 */
    Page effective(VerifiedTenantContext context, ReferenceQuery query);

    /**
     * 在下游保存时复核选择，业务侧、客商和日期由调用方从实际单据传入。
     * @param context 可信租户成员
     * @param agreementId 所选协议标识
     * @param expectedRevisionNo 选择时的正整数版本号，协议版本变化时返回冲突
     * @param lineKey 可选稳定明细标识，指定时必须属于该协议版本及当前业务侧客商
     * @param query 与选择相同的业务筛选条件
     * @return 当前核准版本及所选业务侧明细
     */
    Selection require(VerifiedTenantContext context, UUID agreementId, int expectedRevisionNo,
                      UUID lineKey, ReferenceQuery query);
}
