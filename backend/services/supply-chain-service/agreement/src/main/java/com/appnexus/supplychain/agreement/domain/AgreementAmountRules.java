package com.appnexus.supplychain.agreement.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/** 按协议修订币种计算含税明细金额及折算金额。 */
public final class AgreementAmountRules {
    private AgreementAmountRules() {
    }

    /**
     * 协议修订的折算依据。报告币未配置时，调用方应省略整个折算依据。
     *
     * @param currency 目标币种，ISO 4217
     * @param rate 手工汇率，最多六位小数，同币种由服务端强制为 1
     */
    public record Exchange(Currency currency, BigDecimal rate) {
        public Exchange {
            Objects.requireNonNull(currency, "目标币种必填");
        }
    }

    /** 单行计算结果，金额按两位小数保存，未配置报告币时对应结果为空。 */
    public record LineAmounts(BigDecimal gross, BigDecimal tax, BigDecimal net,
                              BigDecimal netUnitPrice, BigDecimal local,
                              BigDecimal report1, BigDecimal report2) {
    }

    /**
     * 按原币含税单价计算协议行。以已舍入的含税金额为折算基数。
     *
     * @param quantity 数量，必须大于零，最多六位小数
     * @param unitPrice 原币含税单价，必须非负，最多六位小数
     * @param taxRate 税率，范围 [0, 1)，最多四位小数
     * @param currency 原币，ISO 4217
     * @param local 本币折算依据，必填
     * @param report1 报告币一折算依据，未配置时为空
     * @param report2 报告币二折算依据，未配置时为空
     * @return 使用 HALF_UP 舍入的行金额
     * @throws IllegalArgumentException 输入精度、范围或计算结果超出协议数据范围
     */
    public static LineAmounts calculate(BigDecimal quantity, BigDecimal unitPrice, BigDecimal taxRate,
                                        Currency currency, Exchange local, Exchange report1, Exchange report2) {
        requireDecimal(quantity, 24, 6, "数量");
        requireDecimal(unitPrice, 24, 6, "含税单价");
        requireDecimal(taxRate, 7, 4, "税率");
        if (quantity.signum() <= 0 || unitPrice.signum() < 0
                || taxRate.signum() < 0 || taxRate.compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalArgumentException("数量、单价或税率超出取值范围");
        }
        Objects.requireNonNull(currency, "原币必填");
        Objects.requireNonNull(local, "本币折算依据必填");

        BigDecimal gross = amount(quantity.multiply(unitPrice));
        BigDecimal tax = amount(gross.divide(BigDecimal.ONE.add(taxRate), 10, RoundingMode.HALF_UP)
                .multiply(taxRate));
        BigDecimal net = gross.subtract(tax);
        BigDecimal netUnitPrice = net.divide(quantity, 6, RoundingMode.HALF_UP);
        requireDecimal(netUnitPrice, 24, 6, "不含税单价");
        return new LineAmounts(gross, tax, net, netUnitPrice, convert(gross, currency, local),
                convert(gross, currency, report1), convert(gross, currency, report2));
    }

    /**
     * 按展示顺序分摊同一币种的修订金额，末行吸收逐行舍入产生的差额。
     *
     * @param total 原币或折算币种的修订汇总金额，非负，两位小数
     * @param ratios 按结算顺序排列的比例，单项大于零、至多四位小数，合计为 1
     * @return 与输入顺序一致的两位小数金额，合计等于修订汇总金额
     * @throws IllegalArgumentException 金额、比例或分摊结果超出协议数据范围
     */
    public static List<BigDecimal> allocateSettlement(BigDecimal total, List<BigDecimal> ratios) {
        requireDecimal(total, 18, 2, "汇总金额");
        if (total.signum() < 0 || ratios == null || ratios.isEmpty()) {
            throw new IllegalArgumentException("汇总金额须非负且结算比例不能为空");
        }

        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal ratio : ratios) {
            requireDecimal(ratio, 7, 4, "结算比例");
            if (ratio.signum() <= 0 || ratio.compareTo(BigDecimal.ONE) > 0) {
                throw new IllegalArgumentException("结算比例必须大于零且不超过 1");
            }
            sum = sum.add(ratio);
        }
        if (sum.compareTo(BigDecimal.ONE) != 0) {
            throw new IllegalArgumentException("结算比例合计必须为 1");
        }

        var allocations = new ArrayList<BigDecimal>(ratios.size());
        BigDecimal remaining = total.setScale(2, RoundingMode.UNNECESSARY);
        for (int index = 0; index < ratios.size() - 1; index++) {
            BigDecimal share = amount(total.multiply(ratios.get(index)));
            allocations.add(share);
            remaining = remaining.subtract(share);
        }
        if (remaining.signum() < 0) {
            throw new IllegalArgumentException("舍入后末行结算金额小于零");
        }
        allocations.add(remaining);
        return List.copyOf(allocations);
    }

    private static BigDecimal convert(BigDecimal gross, Currency currency, Exchange exchange) {
        if (exchange == null) {
            return null;
        }
        if (currency.equals(exchange.currency())) {
            return gross;
        }
        BigDecimal rate = exchange.rate();
        requireDecimal(rate, 18, 6, "汇率");
        if (rate.signum() <= 0) {
            throw new IllegalArgumentException("汇率必须大于零");
        }
        return amount(gross.multiply(rate));
    }

    private static BigDecimal amount(BigDecimal value) {
        BigDecimal rounded = value.setScale(2, RoundingMode.HALF_UP);
        requireDecimal(rounded, 18, 2, "金额");
        return rounded;
    }

    private static void requireDecimal(BigDecimal value, int precision, int scale, String label) {
        if (value == null) {
            throw new IllegalArgumentException(label + "必填");
        }
        BigDecimal normalized = value.stripTrailingZeros();
        long integerDigits = (long) normalized.precision() - normalized.scale();
        if (normalized.scale() > scale || integerDigits > precision - scale) {
            throw new IllegalArgumentException(label + "超出允许精度");
        }
    }
}
