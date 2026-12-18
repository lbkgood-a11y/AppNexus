package com.appnexus.supplychain.agreement.api.agreement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * 协议草稿的稳定输入契约。
 *
 * <p>金额、税额与折算金额一律由服务端按协议修订币种计算，客户端提交的任何金额都会被忽略。
 * 报告币与法人组织本币由服务端在保存时快照，客户端只提交手工汇率。</p>
 */
public final class AgreementData {
    private AgreementData() {
    }

    /**
     * 协议草稿的完整内容。保存时整体替换工作修订，客户端未提交的子记录会被移除。
     *
     * @param agreementNo 协议编号，租户内唯一，创建后不可改
     * @param agreementType 协议类型 PURCHASE、SALES 或 TRIPARTITE，创建后不可改
     * @param counterAgreementNo 对方协议编号，可空
     * @param agreementNature 协议性质字典值，可空
     * @param tradeType 贸易类型字典值，可空
     * @param signingType 签约类型字典值，可空
     * @param companyId 法人组织，必填且必须是启用的法人组织
     * @param departmentId 业务部门，必填
     * @param staffId 业务员，必填
     * @param counterpartyId 协议方，必填
     * @param supplierId 供应商，采购与三方协议必填
     * @param customerId 主表客户，销售与三方协议必填
     * @param signingDate 签约业务日期，可空
     * @param signingPlace 签约地点，可空
     * @param bidNo 中标编号，可空
     * @param effectiveDate 生效业务日期，草稿可空
     * @param expiryDate 失效业务日期，含当日，草稿可空
     * @param currency 协议原币 ISO 4217，草稿可空
     * @param localRate 原币折本币手工汇率，同币种服务端固定为 1
     * @param report1Rate 原币折第一报告币手工汇率，租户未配置报告币时忽略
     * @param report2Rate 原币折第二报告币手工汇率，租户未配置报告币时忽略
     * @param commissionCurrency 付佣币种 ISO 4217，可空
     * @param commissionBasis 付佣依据字典值，可空
     * @param commissionRate 付佣比例，可空；受字段保护的账号不得提交
     * @param commissionPartyId 付佣客户，可空；受字段保护的账号不得提交
     * @param remark 修订备注，最多 1000 字符
     * @param changeReason 变更原因，仅变更草稿使用，最多 500 字符；提交变更审批时必填
     * @param lines 商品明细，草稿可空，最多 2000 条
     * @param settlements 结算方式，草稿可空
     * @param terms 手工条款，草稿可空
     */
    public record AgreementDraft(
            String agreementNo,
            String agreementType,
            String counterAgreementNo,
            String agreementNature,
            String tradeType,
            String signingType,
            UUID companyId,
            UUID departmentId,
            UUID staffId,
            UUID accountingGroupId,
            UUID counterpartyId,
            UUID supplierId,
            UUID customerId,
            LocalDate signingDate,
            String signingPlace,
            String bidNo,
            LocalDate effectiveDate,
            LocalDate expiryDate,
            String currency,
            BigDecimal localRate,
            BigDecimal report1Rate,
            BigDecimal report2Rate,
            String commissionCurrency,
            String commissionBasis,
            BigDecimal commissionRate,
            UUID commissionPartyId,
            String remark,
            String changeReason,
            List<LineInput> lines,
            List<SettlementInput> settlements,
            List<TermInput> terms) {
        /** @return 不会因外部修改而影响已保存草稿的明细副本 */
        public List<LineInput> lines() {
            return lines == null ? List.of() : List.copyOf(lines);
        }

        /** @return 不会因外部修改而影响已保存草稿的结算副本 */
        public List<SettlementInput> settlements() {
            return settlements == null ? List.of() : List.copyOf(settlements);
        }

        /** @return 不会因外部修改而影响已保存草稿的条款副本 */
        public List<TermInput> terms() {
            return terms == null ? List.of() : List.copyOf(terms);
        }
    }

    /**
     * 商品明细输入。
     *
     * @param lineKey 跨修订稳定明细标识，变更时沿用同一值；新建时为空，由服务端生成
     * @param productId 商品标识，必填
     * @param unitId 商品计量单位标识，必填
     * @param quantity 数量，大于零
     * @param customerId 三方明细客户覆盖值，可空；仅三方协议可填写
     * @param purchaseUnitPrice 采购侧原币含税单价，非适用侧为空
     * @param purchaseTaxRate 采购侧税率，非适用侧为空
     * @param salesUnitPrice 销售侧原币含税单价，非适用侧为空
     * @param salesTaxRate 销售侧税率，非适用侧为空
     * @param remark 明细备注，最多 500 字符
     */
    public record LineInput(UUID lineKey, UUID productId, UUID unitId, BigDecimal quantity,
                            UUID customerId, BigDecimal purchaseUnitPrice, BigDecimal purchaseTaxRate,
                            BigDecimal salesUnitPrice, BigDecimal salesTaxRate, String remark) {
    }

    /**
     * 结算方式输入。
     *
     * @param side 结算侧 PURCHASE 或 SALES，必须与协议类型匹配
     * @param timing 结算时点字典值，必填
     * @param paymentMethod 付款方式字典值，必填
     * @param dueDateBasis 到期日期依据字典值，必填；FIXED_DATE 要求预计日期
     * @param termDays 账期天数，可空或非负
     * @param expectedDate 预计结算业务日期，可空
     * @param ratio 侧内结算比例，大于零且不超过 1
     * @param remark 结算备注，最多 500 字符
     */
    public record SettlementInput(String side, String timing, String paymentMethod, String dueDateBasis,
                                  Integer termDays, LocalDate expectedDate, BigDecimal ratio, String remark) {
    }

    /**
     * 手工条款输入。
     *
     * @param termLevel 条款层级，一至五
     * @param termNo 条款编号，可空
     * @param title 条款标题，必填，最多 200 字符
     * @param content 条款正文，必填，最多两万字符
     */
    public record TermInput(Integer termLevel, String termNo, String title, String content) {
    }
}
