package com.appnexus.supplychain.project.domain.project;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 业务项目金额、税额、双单位、佣金、FOB/CIF 与结构化校验纯领域规则。
 *
 * <p>精度规则（对齐 Q10，全部采用 {@link RoundingMode#HALF_UP}）：
 * 金额保留 2 位小数、单价/数量/换算率保留 6 位小数、税率与佣金比例保留 6 位小数、汇率保留 6 位小数。
 * 报告币按 Q11 由项目修订人工录入；原币与本币/报告币相同时汇率固定为 1。</p>
 */
public final class TradeProjectAmountRules {
    /** 金额小数位（Q10）。 */
    public static final int AMOUNT_SCALE = 2;
    /** 单价、数量与单位换算率小数位（Q10）。 */
    public static final int UNIT_SCALE = 6;
    /** 税率与佣金比例小数位（Q10）。 */
    public static final int RATIO_SCALE = 6;
    /** 汇率小数位（Q10）。 */
    public static final int RATE_SCALE = 6;

    private static final BigDecimal ONE_RATE = BigDecimal.ONE.setScale(RATE_SCALE, RoundingMode.HALF_UP);
    private static final BigDecimal ZERO_AMOUNT = BigDecimal.ZERO.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
    private static final BigDecimal ZERO_RATIO = BigDecimal.ZERO.setScale(RATIO_SCALE, RoundingMode.HALF_UP);

    private TradeProjectAmountRules() {
    }

    /** 多币种折算汇率集合。 */
    public record Rates(
            String currency,
            String localCurrency,
            BigDecimal localRate,
            String report1Currency,
            BigDecimal report1Rate,
            String report2Currency,
            BigDecimal report2Rate) {

        /**
         * 规范化同币种汇率为 1，并校验已录入汇率必须为正数。
         *
         * @return 规范化后的汇率快照
         */
        public Rates normalize() {
            String orig = normalizeCurrency(currency);
            String local = normalizeCurrency(localCurrency);
            String r1 = normalizeCurrency(report1Currency);
            String r2 = normalizeCurrency(report2Currency);
            BigDecimal effLocal = resolveRate(orig, local, localRate, "localRate");
            BigDecimal effR1 = r1 == null ? null : resolveRate(orig, r1, report1Rate, "report1Rate");
            BigDecimal effR2 = r2 == null ? null : resolveRate(orig, r2, report2Rate, "report2Rate");
            return new Rates(orig, local, effLocal, r1, effR1, r2, effR2);
        }

        private static BigDecimal resolveRate(String orig, String target, BigDecimal provided, String field) {
            if (orig != null && orig.equals(target)) {
                return ONE_RATE;
            }
            if (provided == null) {
                return null;
            }
            if (provided.signum() <= 0) {
                throw new IllegalArgumentException(field + " 汇率必须大于 0");
            }
            return provided.setScale(RATE_SCALE, RoundingMode.HALF_UP);
        }

        private static String normalizeCurrency(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            String upper = value.trim().toUpperCase();
            if (upper.length() != 3) {
                throw new IllegalArgumentException("币种须为 3 位 ISO 4217 编码：" + upper);
            }
            return upper;
        }
    }

    /** 服务端计算后的明细数值快照（采销通用）。 */
    public record CalculatedLine(
            BigDecimal contractQty,
            BigDecimal standardQty,
            BigDecimal conversionRate,
            BigDecimal taxPrice,
            BigDecimal taxAmt,
            BigDecimal vatRate,
            BigDecimal vatAmt,
            BigDecimal netPrice,
            BigDecimal netAmt,
            BigDecimal stdAmt,
            BigDecimal report1Amt,
            BigDecimal report2Amt,
            BigDecimal brightCmsRate,
            BigDecimal brightCmsPrice,
            BigDecimal brightCmsAmt,
            BigDecimal brightCmsLocalAmt,
            BigDecimal brightCmsReport1Amt,
            BigDecimal brightCmsReport2Amt,
            BigDecimal darkCmsRate,
            BigDecimal darkCmsPrice,
            BigDecimal darkCmsAmt,
            BigDecimal darkCmsLocalAmt,
            BigDecimal darkCmsReport1Amt,
            BigDecimal darkCmsReport2Amt,
            BigDecimal fobAmt,
            BigDecimal fobLocalAmt,
            BigDecimal fobReport1Amt,
            BigDecimal fobReport2Amt,
            BigDecimal cifAmt,
            BigDecimal cifLocalAmt,
            BigDecimal cifReport1Amt,
            BigDecimal cifReport2Amt) {
    }

    /** 单侧明细汇总金额。 */
    public record SideTotals(BigDecimal original, BigDecimal local, BigDecimal report1, BigDecimal report2) {
        /** @return 空明细汇总（四币种均为零或空） */
        public static SideTotals empty(Rates rates) {
            return new SideTotals(
                    ZERO_AMOUNT,
                    rates.localRate() == null ? null : ZERO_AMOUNT,
                    rates.report1Rate() == null ? null : ZERO_AMOUNT,
                    rates.report2Rate() == null ? null : ZERO_AMOUNT);
        }
    }

    /**
     * 计算单条采/销规划明细的全部派生数量、金额、税额、佣金与 FOB/CIF 折算额。
     *
     * @param contractQty 合同/交易数量，必须大于 0
     * @param conversionRate 单位换算率，为空时按 1 处理，必须大于 0
     * @param taxPrice 含税单价，非负
     * @param vatRate 税率小数（0–1），为空按 0 处理
     * @param brightCmsRate 明佣比例（0–1），可空
     * @param darkCmsRate 暗佣比例（0–1），可空
     * @param fobAmt FOB 原币预估金额，可空
     * @param cifAmt CIF 原币预估金额，可空
     * @param produceDate 生产日期，可空
     * @param invalidDate 失效日期，可空；不可早于生产日期
     * @param rates 已规范化的汇率快照
     * @return 计算完成且按精度舍入的明细值对象
     */
    public static CalculatedLine calculateLine(
            BigDecimal contractQty,
            BigDecimal conversionRate,
            BigDecimal taxPrice,
            BigDecimal vatRate,
            BigDecimal brightCmsRate,
            BigDecimal darkCmsRate,
            BigDecimal fobAmt,
            BigDecimal cifAmt,
            LocalDate produceDate,
            LocalDate invalidDate,
            Rates rates) {
        if (contractQty == null || contractQty.signum() <= 0) {
            throw new IllegalArgumentException("交易数量必须大于 0");
        }
        BigDecimal effConv = conversionRate == null ? BigDecimal.ONE : conversionRate;
        if (effConv.signum() <= 0) {
            throw new IllegalArgumentException("单位换算率必须大于 0");
        }
        if (taxPrice == null || taxPrice.signum() < 0) {
            throw new IllegalArgumentException("含税单价不能为负数");
        }
        BigDecimal effVat = validateRatio(vatRate == null ? BigDecimal.ZERO : vatRate, "增值税率");
        BigDecimal effBright = brightCmsRate == null ? null : validateRatio(brightCmsRate, "明佣比例");
        BigDecimal effDark = darkCmsRate == null ? null : validateRatio(darkCmsRate, "暗佣比例");
        if (produceDate != null && invalidDate != null && invalidDate.isBefore(produceDate)) {
            throw new IllegalArgumentException("失效日期不能早于生产日期");
        }

        BigDecimal qty = contractQty.setScale(UNIT_SCALE, RoundingMode.HALF_UP);
        BigDecimal conv = effConv.setScale(UNIT_SCALE, RoundingMode.HALF_UP);
        BigDecimal stdQty = qty.multiply(conv).setScale(UNIT_SCALE, RoundingMode.HALF_UP);
        BigDecimal price = taxPrice.setScale(UNIT_SCALE, RoundingMode.HALF_UP);
        BigDecimal taxAmt = qty.multiply(price).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal divisor = BigDecimal.ONE.add(effVat);
        BigDecimal netAmt = taxAmt.divide(divisor, AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal vatAmt = taxAmt.subtract(netAmt).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal netPrice = price.divide(divisor, UNIT_SCALE, RoundingMode.HALF_UP);

        BigDecimal brightPrice = effBright == null ? null : price.multiply(effBright).setScale(UNIT_SCALE, RoundingMode.HALF_UP);
        BigDecimal brightAmt = effBright == null ? null : taxAmt.multiply(effBright).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal darkPrice = effDark == null ? null : price.multiply(effDark).setScale(UNIT_SCALE, RoundingMode.HALF_UP);
        BigDecimal darkAmt = effDark == null ? null : taxAmt.multiply(effDark).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal fob = fobAmt == null ? null : fobAmt.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal cif = cifAmt == null ? null : cifAmt.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);

        return new CalculatedLine(
                qty, stdQty, conv,
                price, taxAmt, effVat, vatAmt, netPrice, netAmt,
                convert(taxAmt, rates.localRate()),
                convert(taxAmt, rates.report1Rate()),
                convert(taxAmt, rates.report2Rate()),
                effBright, brightPrice, brightAmt,
                convert(brightAmt, rates.localRate()),
                convert(brightAmt, rates.report1Rate()),
                convert(brightAmt, rates.report2Rate()),
                effDark, darkPrice, darkAmt,
                convert(darkAmt, rates.localRate()),
                convert(darkAmt, rates.report1Rate()),
                convert(darkAmt, rates.report2Rate()),
                fob, convert(fob, rates.localRate()), convert(fob, rates.report1Rate()), convert(fob, rates.report2Rate()),
                cif, convert(cif, rates.localRate()), convert(cif, rates.report1Rate()), convert(cif, rates.report2Rate()));
    }

    /**
     * 汇总单侧全部明细的多币种含税金额。
     *
     * @param lines 计算后的明细列表
     * @param rates 已规范化汇率
     * @return 四币种汇总
     */
    public static SideTotals sum(List<CalculatedLine> lines, Rates rates) {
        if (lines == null || lines.isEmpty()) {
            return SideTotals.empty(rates);
        }
        BigDecimal orig = ZERO_AMOUNT;
        BigDecimal local = rates.localRate() == null ? null : ZERO_AMOUNT;
        BigDecimal r1 = rates.report1Rate() == null ? null : ZERO_AMOUNT;
        BigDecimal r2 = rates.report2Rate() == null ? null : ZERO_AMOUNT;
        for (CalculatedLine line : lines) {
            orig = orig.add(line.taxAmt());
            if (local != null && line.stdAmt() != null) {
                local = local.add(line.stdAmt());
            }
            if (r1 != null && line.report1Amt() != null) {
                r1 = r1.add(line.report1Amt());
            }
            if (r2 != null && line.report2Amt() != null) {
                r2 = r2.add(line.report2Amt());
            }
        }
        return new SideTotals(
                orig.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP),
                local == null ? null : local.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP),
                r1 == null ? null : r1.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP),
                r2 == null ? null : r2.setScale(AMOUNT_SCALE, RoundingMode.HALF_UP));
    }

    /**
     * 校验提交审批时业务要素对应的采购/销售规划明细非空（不自动删行）。
     *
     * @param elements 已选结构化业务要素集合
     * @param purCategories 当前采购明细类别列表
     * @param saleCategories 当前销售明细类别列表
     * @return 缺失说明；全部满足时返回 {@code null}
     */
    public static String missingElementLines(Set<ProjectElement> elements,
                                             Collection<ProjectDetailCategory> purCategories,
                                             Collection<ProjectDetailCategory> saleCategories) {
        if (elements == null || elements.isEmpty()) {
            return "请至少选择一项业务要素";
        }
        Set<ProjectDetailCategory> presentPur = new HashSet<>(purCategories);
        Set<ProjectDetailCategory> presentSale = new HashSet<>(saleCategories);
        for (ProjectDetailCategory required : ProjectElement.requiredPurchaseCategories(elements)) {
            if (!presentPur.contains(required)) {
                return "所选业务要素要求至少包含一条 " + required.name() + " 采购明细";
            }
        }
        for (ProjectDetailCategory required : ProjectElement.requiredSaleCategories(elements)) {
            if (!presentSale.contains(required)) {
                return "所选业务要素要求至少包含一条 " + required.name() + " 销售明细";
            }
        }
        return null;
    }

    /**
     * 检查父项目引用是否会造成自引用或环路。
     *
     * @param selfId 当前项目 UUID
     * @param parentId 拟设置的父项目 UUID
     * @param ancestorChain 自 parentId 起向上追溯到的祖先 UUID 列表（由存储层读取）
     * @return 若存在自引用或环路返回 true
     */
    public static boolean formsParentCycle(UUID selfId, UUID parentId, Collection<UUID> ancestorChain) {
        if (parentId == null) {
            return false;
        }
        if (parentId.equals(selfId)) {
            return true;
        }
        return ancestorChain != null && ancestorChain.contains(selfId);
    }

    private static BigDecimal validateRatio(BigDecimal value, String label) {
        if (value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(label + " 必须在 0 至 1 之间（小数形式）");
        }
        return value.setScale(RATIO_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal convert(BigDecimal amount, BigDecimal rate) {
        if (amount == null || rate == null) {
            return null;
        }
        return amount.multiply(rate).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
    }

    /** @return 零比例常量（6 位精度） */
    public static BigDecimal zeroRatio() {
        return ZERO_RATIO;
    }
}
