package com.appnexus.supplychain.agreement.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 协议修订的结构与提交规则。网络引用由应用层按可信租户复核，金额始终由服务端计算。
 */
public final class AgreementRevision {
    private static final Pattern AGREEMENT_NUMBER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final int MAX_LINES = 2000;

    private AgreementRevision() {}

    /** 协议类型在创建后固定，三方协议同时具有采购和销售两侧。 */
    public enum Type {
        PURCHASE, SALES, TRIPARTITE;

        private boolean hasSide(Side side) {
            return this == TRIPARTITE || name().equals(side.name());
        }
    }

    /** 明细价格和结算记录的业务侧。 */
    public enum Side { PURCHASE, SALES }

    /**
     * 修订的客商标识。
     *
     * @param counterpartyId 独立协议方，必填，新建时由用户确认默认值
     * @param supplierId 供应商，采购和三方协议必填
     * @param customerId 主表客户，销售和三方协议必填
     */
    public record Parties(UUID counterpartyId, UUID supplierId, UUID customerId) {}

    /**
     * 每侧的原币价格条件。
     *
     * @param unitPrice 含税单价，非负，最多六位小数
     * @param taxRate 税率，范围 [0, 1)，最多四位小数
     */
    public record PriceTerms(BigDecimal unitPrice, BigDecimal taxRate) {}

    /**
     * 用户输入的修订明细。无继承覆盖时，三方明细使用当前修订主表客户。
     *
     * @param productId 商品标识
     * @param unitId 商品计量单位标识
     * @param quantity 数量，大于零，最多六位小数
     * @param customerOverride 三方明细的客户覆盖标识，可空
     * @param purchase 采购侧价格组，非适用时为空
     * @param sales 销售侧价格组，非适用时为空
     */
    public record Line(UUID productId, UUID unitId, BigDecimal quantity, UUID customerOverride,
                       PriceTerms purchase, PriceTerms sales) {}

    /**
     * 客户解析结果。持久化时同时写入有效客户和继承标识，历史版本保留保存时的有效客户。
     *
     * @param effectiveCustomerId 仅三方协议保存实际有效客户，其他类型为空
     * @param inheritsCustomer 三方明细未指定覆盖时为 true
     */
    public record LineCustomer(UUID effectiveCustomerId, boolean inheritsCustomer) {}

    /**
     * 结算记录的校验数据。
     *
     * @param side 采购或销售侧
     * @param timing 已登记的结算时点业务值
     * @param paymentMethod 已登记的付款方式业务值
     * @param dueDateBasis 已登记的日期依据，FIXED_DATE 要求预计日期
     * @param termDays 账期天数，可空或非负
     * @param expectedDate 预计结算业务日
     * @param ratio 侧内比例，大于零且不超过 1，最多四位小数
     */
    public record Settlement(Side side, String timing, String paymentMethod, String dueDateBasis,
                             Integer termDays, LocalDate expectedDate, BigDecimal ratio) {}

    /**
     * 手工条款的校验数据。
     *
     * @param termLevel 条款层级，范围 1 至 5
     * @param termNo 手工条款编号，可空，最多 32 字符
     * @param title 条款标题，必填，最多 200 字符
     * @param content 条款正文，必填，最多两万字符
     */
    public record Term(int termLevel, String termNo, String title, String content) {}

    /**
     * 协议内容校验失败，含稳定错误码和输入字段位置。
     */
    public static final class Invalid extends IllegalArgumentException {
        private final String code;
        private final String field;

        private Invalid(String code, String field, String message) {
            super(message);
            this.code = code;
            this.field = field;
        }

        /** @return 对应协议接口的稳定业务错误码 */
        public String code() {
            return code;
        }

        /** @return 发生校验错误的字段，集合索引从零开始 */
        public String field() {
            return field;
        }
    }

    /**
     * 校验协议号格式。租户内唯一性由持久化约束保证。
     *
     * @param number 手工录入或编码服务生成的协议号，最多 64 字符
     * @throws Invalid 协议号为空或不符合格式
     */
    public static void requireAgreementNumber(String number) {
        if (number == null || !AGREEMENT_NUMBER.matcher(number).matches()) {
            throw invalid("agreementNo", "协议编号须以字母或数字开头，最多 64 个字符");
        }
    }

    /**
     * 校验客商结构、日期、明细和结算侧。对整组明细重算有效客户，再按商品和有效客户查重。
     *
     * @param type 已确定的协议类型
     * @param parties 修订的客商标识，引用资格由应用层校验
     * @param effectiveDate 生效业务日，草稿允许为空
     * @param expiryDate 失效业务日，草稿允许为空
     * @param lines 明细集合，草稿可以为空集合，最多 2000 条
     * @param settlements 结算集合，草稿可以为空集合
     * @return 按明细输入顺序排列的有效客户映射
     * @throws Invalid 类型结构、日期、价格或有效客户唯一性不满足
     */
    public static List<LineCustomer> validateDraft(Type type, Parties parties, LocalDate effectiveDate,
                                                   LocalDate expiryDate, List<Line> lines,
                                                   List<Settlement> settlements) {
        Objects.requireNonNull(type, "协议类型必填");
        if (parties.counterpartyId() == null) {
            throw invalid("counterpartyId", "协议方必填");
        }
        validateParty(type.hasSide(Side.PURCHASE), parties.supplierId(), "supplierId");
        validateParty(type.hasSide(Side.SALES), parties.customerId(), "customerId");
        if (effectiveDate != null && expiryDate != null && expiryDate.isBefore(effectiveDate)) {
            throw invalid("expiryDate", "失效日期不得早于生效日期");
        }
        if (lines.size() > MAX_LINES) {
            throw invalid("lines", "协议最多支持 2000 条明细");
        }

        var customers = new java.util.ArrayList<LineCustomer>(lines.size());
        Set<ProductCustomer> uniqueProducts = new HashSet<>();
        for (int index = 0; index < lines.size(); index++) {
            String field = "lines[" + index + "]";
            Line line = lines.get(index);
            LineCustomer customer = validateLine(type, parties.customerId(), line, field);
            if (!uniqueProducts.add(new ProductCustomer(line.productId(), customer.effectiveCustomerId()))) {
                throw invalid(field + ".productId", "该商品与有效客户已存在于本修订");
            }
            customers.add(customer);
        }
        for (int index = 0; index < settlements.size(); index++) {
            validateSettlement(type, settlements.get(index), "settlements[" + index + "]");
        }
        return List.copyOf(customers);
    }

    /**
     * 在草稿结构校验之后校验提交必填条件和每侧结算比例。
     *
     * @param type 已确定的协议类型
     * @param effectiveDate 必填生效业务日
     * @param expiryDate 必填失效业务日
     * @param currency 必填原币，ISO 4217
     * @param local 必填法人组织本币折算依据
     * @param report1 第一报告币折算依据，未配置时为空
     * @param report2 第二报告币折算依据，未配置时为空
     * @param lines 已验证的明细，至少一行
     * @param settlements 已验证的结算记录，每个适用侧比例须合计 1
     * @param change 是否提交变更修订
     * @param changeReason 提交变更时必填，最多 500 字符
     * @throws Invalid 必填项缺失或结算比例不匹配
     */
    public static void validateSubmission(Type type, LocalDate effectiveDate, LocalDate expiryDate,
                                          Currency currency, AgreementAmountRules.Exchange local,
                                          AgreementAmountRules.Exchange report1, AgreementAmountRules.Exchange report2,
                                          List<Line> lines, List<Settlement> settlements,
                                          boolean change, String changeReason) {
        if (effectiveDate == null || expiryDate == null) {
            throw invalid(effectiveDate == null ? "effectiveDate" : "expiryDate", "生效日期和失效日期必填");
        }
        if (lines.isEmpty()) {
            throw new Invalid("AGREEMENT_LINES_REQUIRED", "lines", "提交时须至少填写一条明细");
        }
        if (currency == null) {
            throw invalid("currency", "原币必填");
        }
        if (local == null) {
            throw new Invalid("AGREEMENT_LOCAL_CURRENCY_UNCONFIGURED", "companyId", "法人组织尚未配置本币");
        }
        validateRate(currency, local, "localRate");
        validateRate(currency, report1, "report1Rate");
        validateRate(currency, report2, "report2Rate");
        if (change && (changeReason == null || changeReason.isBlank()
                || changeReason.codePointCount(0, changeReason.length()) > 500)) {
            throw invalid("changeReason", "变更原因必填且不得超过 500 字符");
        }
        EnumSet<Side> applicableSides = EnumSet.allOf(Side.class);
        applicableSides.removeIf(side -> !type.hasSide(side));
        for (Side side : applicableSides) {
            BigDecimal ratio = settlements.stream().filter(settlement -> settlement.side() == side)
                    .map(Settlement::ratio).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (ratio.compareTo(BigDecimal.ONE) != 0) {
                throw new Invalid("AGREEMENT_SETTLEMENT_MISMATCH", "settlements",
                        side.name() + " 侧结算比例合计须等于 1");
            }
        }
    }

    /**
     * 校验手工条款集合的结构与长度。
     *
     * @param terms 条款集合，草稿可以为空集合
     * @throws Invalid 层级越界、标题或正文缺失、任一文本超出存储长度
     */
    public static void validateTerms(List<Term> terms) {
        for (int index = 0; index < terms.size(); index++) {
            String field = "terms[" + index + "]";
            Term term = terms.get(index);
            if (term == null || term.termLevel() < 1 || term.termLevel() > 5) {
                throw invalid(field + ".termLevel", "条款层级须在一至五之间");
            }
            requireLength(term.termNo(), 32, field + ".termNo");
            if (blank(term.title())) {
                throw invalid(field + ".title", "条款标题必填");
            }
            requireLength(term.title(), 200, field + ".title");
            if (blank(term.content())) {
                throw invalid(field + ".content", "条款正文必填");
            }
            requireLength(term.content(), 20000, field + ".content");
        }
    }

    /**
     * 校验可空文本不超过存储长度。
     *
     * @param value 待保存文本，可空
     * @param max 最大字符数
     * @param field 输入字段位置
     * @throws Invalid 文本超出长度
     */
    public static void requireLength(String value, int max, String field) {
        if (value != null && value.codePointCount(0, value.length()) > max) {
            throw invalid(field, "内容不得超过 " + max + " 个字符");
        }
    }

    private static void validateParty(boolean required, UUID id, String field) {
        if (required != (id != null)) {
            throw new Invalid("AGREEMENT_PARTY_TYPE_INVALID", field, "客商字段与协议类型不匹配");
        }
    }

    private static LineCustomer validateLine(Type type, UUID defaultCustomer, Line line, String field) {
        if (line == null || line.productId() == null || line.unitId() == null) {
            throw invalid(field, "明细商品与计量单位必填");
        }
        if (type != Type.TRIPARTITE && line.customerOverride() != null) {
            throw invalid(field + ".customerId", "仅三方协议可填写明细客户");
        }
        if (!decimalFits(line.quantity(), 24, 6) || line.quantity().signum() <= 0) {
            throw invalid(field + ".quantity", "数量须大于零且符合允许精度");
        }
        validatePrice(type.hasSide(Side.PURCHASE), line.purchase(), field + ".purchase");
        validatePrice(type.hasSide(Side.SALES), line.sales(), field + ".sales");
        if (type != Type.TRIPARTITE) {
            return new LineCustomer(null, false);
        }
        return line.customerOverride() == null
                ? new LineCustomer(defaultCustomer, true)
                : new LineCustomer(line.customerOverride(), false);
    }

    private static void validatePrice(boolean required, PriceTerms price, String field) {
        if (required != (price != null)) {
            throw invalid(field, "价格组与协议类型不匹配");
        }
        if (price == null) {
            return;
        }
        if (!decimalFits(price.unitPrice(), 24, 6) || price.unitPrice().signum() < 0) {
            throw invalid(field + ".unitPrice", "含税单价须非负且符合允许精度");
        }
        if (!decimalFits(price.taxRate(), 7, 4) || price.taxRate().signum() < 0
                || price.taxRate().compareTo(BigDecimal.ONE) >= 0) {
            throw invalid(field + ".taxRate", "税率须在 [0, 1) 内且符合允许精度");
        }
    }

    private static void validateSettlement(Type type, Settlement settlement, String field) {
        if (settlement == null || settlement.side() == null || !type.hasSide(settlement.side())) {
            throw invalid(field + ".side", "结算侧与协议类型不匹配");
        }
        if (blank(settlement.timing()) || blank(settlement.paymentMethod()) || blank(settlement.dueDateBasis())) {
            throw invalid(field, "结算时点、付款方式和日期依据必填");
        }
        if ("FIXED_DATE".equals(settlement.dueDateBasis()) && settlement.expectedDate() == null) {
            throw invalid(field + ".expectedDate", "指定日期结算须填写预计日期");
        }
        if (settlement.termDays() != null && settlement.termDays() < 0) {
            throw invalid(field + ".termDays", "账期天数须非负");
        }
        if (!decimalFits(settlement.ratio(), 7, 4) || settlement.ratio().signum() <= 0
                || settlement.ratio().compareTo(BigDecimal.ONE) > 0) {
            throw invalid(field + ".ratio", "结算比例须在 (0, 1] 内且符合允许精度");
        }
    }

    private static void validateRate(Currency currency, AgreementAmountRules.Exchange exchange, String field) {
        if (exchange == null || currency.equals(exchange.currency())) {
            return;
        }
        BigDecimal rate = exchange.rate();
        if (rate == null) {
            throw new Invalid("AGREEMENT_RATE_REQUIRED", field, "折算汇率必填");
        }
        if (!decimalFits(rate, 18, 6) || rate.signum() <= 0) {
            throw invalid(field, "汇率须大于零且符合允许精度");
        }
    }

    private static boolean decimalFits(BigDecimal value, int precision, int scale) {
        if (value == null) {
            return false;
        }
        BigDecimal normalized = value.stripTrailingZeros();
        return normalized.scale() <= scale && (long) normalized.precision() - normalized.scale() <= precision - scale;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static Invalid invalid(String field, String message) {
        return new Invalid("AGREEMENT_INVALID", field, message);
    }

    private record ProductCustomer(UUID productId, UUID customerId) {}
}
