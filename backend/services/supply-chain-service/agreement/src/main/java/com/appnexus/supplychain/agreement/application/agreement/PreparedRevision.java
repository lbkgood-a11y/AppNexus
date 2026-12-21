package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.supplychain.agreement.domain.AgreementAmountRules.LineAmounts;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 已完成校验和金额计算的协议修订内容，供持久化端口在同一事务内写入。
 * 金额一律由服务端按本记录携带的币种与汇率得出，调用方不得再加工。
 * 标识一律使用规范 UUID 文本，便于固定 SQL 直接绑定。
 * changeReason 只在变更草稿保存时写入，提交变更审批时由提交校验要求非空。
 */
public record PreparedRevision(
        String agreementNo,
        AgreementRevision.Type type,
        String counterAgreementNo,
        String agreementNature,
        String tradeType,
        String signingType,
        String companyId,
        String departmentId,
        String staffId,
        String accountingGroupId,
        String counterpartyId,
        String supplierId,
        String customerId,
        LocalDate signingDate,
        String signingPlace,
        String bidNo,
        LocalDate effectiveDate,
        LocalDate expiryDate,
        String currency,
        String localCurrency,
        BigDecimal localRate,
        String report1Currency,
        BigDecimal report1Rate,
        String report2Currency,
        BigDecimal report2Rate,
        String commissionCurrency,
        String commissionBasis,
        BigDecimal commissionRate,
        String commissionPartyId,
        String remark,
        String changeReason,
        List<Line> lines,
        List<Settlement> settlements,
        List<Term> terms,
        Totals purchase,
        Totals sales) {

    /**
     * 单侧汇总金额。
     *
     * @param amount 原币含税汇总
     * @param localAmount 本币含税汇总
     * @param report1Amount 第一报告币含税汇总，未配置为空
     * @param report2Amount 第二报告币含税汇总，未配置为空
     */
    public record Totals(BigDecimal amount, BigDecimal localAmount,
                         BigDecimal report1Amount, BigDecimal report2Amount) {
        /** @return 尚未填写任何金额的空汇总 */
        public static Totals empty() {
            return new Totals(null, null, null, null);
        }
    }

    /**
     * 已解析有效客户并完成金额计算的明细。
     *
     * @param lineKey 跨修订稳定明细标识，UUID 文本
     * @param productId 商品标识，UUID 文本
     * @param unitId 计量单位标识，UUID 文本
     * @param quantity 数量
     * @param customerId 三方明细的有效客户，UUID 文本，其他类型为空
     * @param inheritsCustomer 三方明细未指定覆盖时为 true
     * @param purchaseUnitPrice 采购侧含税单价
     * @param purchaseTaxRate 采购侧税率
     * @param purchase 采购侧计算金额，非适用侧为空
     * @param salesUnitPrice 销售侧含税单价
     * @param salesTaxRate 销售侧税率
     * @param sales 销售侧计算金额，非适用侧为空
     * @param remark 明细备注
     */
    public record Line(String lineKey, String productId, String unitId, BigDecimal quantity,
                       String customerId, boolean inheritsCustomer,
                       BigDecimal purchaseUnitPrice, BigDecimal purchaseTaxRate, LineAmounts purchase,
                       BigDecimal salesUnitPrice, BigDecimal salesTaxRate, LineAmounts sales,
                       String remark) {
    }

    /**
     * 已完成金额分摊的结算记录。
     *
     * @param side 结算侧
     * @param timing 结算时点字典值
     * @param paymentMethod 付款方式字典值
     * @param dueDateBasis 到期日期依据字典值
     * @param termDays 账期天数
     * @param expectedDate 预计结算业务日期
     * @param ratio 侧内比例
     * @param amount 原币结算金额，比例未合计为 1 时为空
     * @param localAmount 本币结算金额
     * @param report1Amount 第一报告币结算金额
     * @param report2Amount 第二报告币结算金额
     * @param remark 结算备注
     */
    public record Settlement(AgreementRevision.Side side, String timing, String paymentMethod,
                             String dueDateBasis, Integer termDays, LocalDate expectedDate, BigDecimal ratio,
                             BigDecimal amount, BigDecimal localAmount,
                             BigDecimal report1Amount, BigDecimal report2Amount, String remark) {
    }

    /**
     * 手工条款。
     *
     * @param termLevel 条款层级
     * @param termNo 条款编号
     * @param title 条款标题
     * @param content 条款正文
     */
    public record Term(int termLevel, String termNo, String title, String content) {
    }
}
