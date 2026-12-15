package com.appnexus.supplychain.agreement.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.function.Function;

/**
 * 计算单个协议修订的各侧金额和结算分摊。仅在输入结构与外部币种依据校验后调用。
 */
public final class AgreementPricing {
    private AgreementPricing() {}

    /**
     * 币种金额投影。未配置报告币时对应金额为空。
     *
     * @param original 原币含税金额
     * @param local 本币含税金额
     * @param report1 第一报告币含税金额
     * @param report2 第二报告币含税金额
     */
    public record Amounts(BigDecimal original, BigDecimal local, BigDecimal report1, BigDecimal report2) {}

    /**
     * 单侧计算结果，与输入明细及该侧结算记录顺序一致。
     *
     * @param lines 该侧所有明细的金额
     * @param total 该侧金额合计，按已舍入行累加
     * @param settlements 同侧结算金额，与传入分摊顺序一致
     */
    public record SideAmounts(List<AgreementAmountRules.LineAmounts> lines, Amounts total,
                              List<Amounts> settlements) {}

    /**
     * 一次性计算适用侧的金额。三方协议由调用方按侧独立调用。
     *
     * @param side 已验证的适用侧
     * @param lines 按修订明细顺序排列，必须包含该侧价格组
     * @param settlements 按 sortOrder、id 升序排列；空集合表示草稿暂无结算
     * @param original 原币 ISO 4217
     * @param local 本币折算依据
     * @param report1 第一报告币折算依据，未配置时为空
     * @param report2 第二报告币折算依据，未配置时为空
     * @return 单侧金额和结算分摊，比例未凑齐的草稿仅计算明细及汇总
     * @throws IllegalArgumentException 金额超过数据库精度或完整分摊会产生负数
     */
    public static SideAmounts calculate(AgreementRevision.Side side, List<AgreementRevision.Line> lines,
                                       List<AgreementRevision.Settlement> settlements,
                                       Currency original, AgreementAmountRules.Exchange local,
                                       AgreementAmountRules.Exchange report1,
                                       AgreementAmountRules.Exchange report2) {
        Function<AgreementRevision.Line, AgreementRevision.PriceTerms> price = switch (side) {
            case PURCHASE -> AgreementRevision.Line::purchase;
            case SALES -> AgreementRevision.Line::sales;
        };
        var amounts = lines.stream().map(line -> {
            var terms = price.apply(line);
            return AgreementAmountRules.calculate(line.quantity(), terms.unitPrice(), terms.taxRate(),
                    original, local, report1, report2);
        }).toList();
        var total = new Amounts(sum(amounts, AgreementAmountRules.LineAmounts::gross),
                sum(amounts, AgreementAmountRules.LineAmounts::local),
                report1 == null ? null : sum(amounts, AgreementAmountRules.LineAmounts::report1),
                report2 == null ? null : sum(amounts, AgreementAmountRules.LineAmounts::report2));
        var ratios = settlements.stream().filter(settlement -> settlement.side() == side)
                .map(AgreementRevision.Settlement::ratio).toList();
        if (ratios.stream().reduce(BigDecimal.ZERO, BigDecimal::add).compareTo(BigDecimal.ONE) != 0) {
            return new SideAmounts(amounts, total, List.of());
        }
        var originals = AgreementAmountRules.allocateSettlement(total.original(), ratios);
        var locals = AgreementAmountRules.allocateSettlement(total.local(), ratios);
        var reports1 = total.report1() == null ? null : AgreementAmountRules.allocateSettlement(total.report1(), ratios);
        var reports2 = total.report2() == null ? null : AgreementAmountRules.allocateSettlement(total.report2(), ratios);
        var allocated = new ArrayList<Amounts>(ratios.size());
        for (int index = 0; index < ratios.size(); index++) {
            allocated.add(new Amounts(originals.get(index), locals.get(index),
                    reports1 == null ? null : reports1.get(index), reports2 == null ? null : reports2.get(index)));
        }
        return new SideAmounts(amounts, total, List.copyOf(allocated));
    }

    private static BigDecimal sum(List<AgreementAmountRules.LineAmounts> amounts,
                                  Function<AgreementAmountRules.LineAmounts, BigDecimal> column) {
        BigDecimal result = amounts.stream().map(column).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        if (result.precision() > 18) {
            throw new IllegalArgumentException("协议修订汇总金额超出允许精度");
        }
        return result;
    }
}
