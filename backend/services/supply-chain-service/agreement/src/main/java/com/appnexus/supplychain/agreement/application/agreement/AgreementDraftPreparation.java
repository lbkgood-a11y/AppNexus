package com.appnexus.supplychain.agreement.application.agreement;

import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_CUSTOMER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_PARTNER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_SUPPLIER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.PRODUCT;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.PRODUCT_UNIT;

import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.AgreementDraft;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.LineInput;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.SettlementInput;
import com.appnexus.supplychain.agreement.api.agreement.AgreementData.TermInput;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementDraftWriter.LockedDraft;
import com.appnexus.supplychain.agreement.application.agreement.PreparedRevision.Line;
import com.appnexus.supplychain.agreement.application.agreement.PreparedRevision.Settlement;
import com.appnexus.supplychain.agreement.application.agreement.PreparedRevision.Term;
import com.appnexus.supplychain.agreement.application.agreement.PreparedRevision.Totals;
import com.appnexus.supplychain.agreement.domain.Agreement;
import com.appnexus.supplychain.agreement.domain.AgreementAmountRules;
import com.appnexus.supplychain.agreement.domain.AgreementAmountRules.Exchange;
import com.appnexus.supplychain.agreement.domain.AgreementAmountRules.LineAmounts;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 协议草稿的校验与金额计算。
 *
 * <p>本类只负责把客户端输入转换为可持久化的修订内容，不做任何授权判断：
 * 引用资格、组织归属和字段保护分别来自统一权限计划与主数据公开端口。
 * 金额一律按修订币种和汇率由服务端计算，客户端传入的金额不参与。</p>
 */
public final class AgreementDraftPreparation {
    private static final Set<String> TYPES = Set.of("PURCHASE", "SALES", "TRIPARTITE");
    private static final BigDecimal ONE = BigDecimal.ONE.setScale(6);

    private final AgreementReferenceChecks references;
    private final AgreementOrganizationChecks organizations;
    private final AgreementCurrencySettings currencies;

    /**
     * @param references 引用资格的批量校验端口
     * @param organizations 组织归属与法人本币校验端口
     * @param currencies 租户报告币设置端口
     */
    public AgreementDraftPreparation(AgreementReferenceChecks references,
                                     AgreementOrganizationChecks organizations,
                                     AgreementCurrencySettings currencies) {
        this.references = references;
        this.organizations = organizations;
        this.currencies = currencies;
    }

    /**
     * 校验草稿并计算全部金额。
     *
     * @param context 可信租户成员
     * @param plan 本次写入的权威许可计划，用于字段保护
     * @param locked 已锁定的草稿上下文；新建时协议号和类型为空
     * @param draft 客户端提交的草稿内容
     * @return 可直接持久化的修订内容
     * @throws AgreementRejection 输入不合法、引用不可用或受保护字段被提交时抛出
     */
    public PreparedRevision prepare(VerifiedTenantContext context, AccessPlan plan,
                                    LockedDraft locked, AgreementDraft draft) {
        if (draft == null) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID");
        }
        AgreementRevision.Type type = resolveType(plan, locked, draft);
        String agreementNo = resolveAgreementNo(plan, locked, draft);
        if (draft.companyId() == null || draft.departmentId() == null || draft.staffId() == null) {
            throw invalid("companyId", "法人组织、业务部门和业务员必填");
        }
        if (draft.counterpartyId() == null) {
            throw invalid("counterpartyId", "协议方必填");
        }

        var lines = toLines(draft.lines());
        var settlements = toSettlements(draft.settlements());
        var terms = toTerms(draft.terms());
        validateTextLengths(draft);
        requireReferences(context, draft, lines);
        String localCurrency = organizations.requireLegalEntityCurrency(context, draft.companyId(),
                draft.departmentId(), draft.staffId());

        var customers = validate(type, draft, lines, settlements);
        AgreementRevision.validateTerms(terms.stream()
                .map(term -> new AgreementRevision.Term(term.termLevel(), term.termNo(), term.title(), term.content()))
                .toList());

        var commissionRate = protectedRate(plan, draft.commissionRate(), locked.revision());
        var commissionPartyId = protectedParty(plan, draft.commissionPartyId(), locked.revision());
        requireCommissionCurrency(draft.commissionCurrency());

        // 审批事实字段可被配置为只读；受限账号只能原样回传或省略，不能改变原值。
        String submittedCurrency = restrictedText(plan, "currency", draft.currency(), locked.revision(), "currency");
        LocalDate effectiveDate = restrictedDate(plan, "effectiveDate", draft.effectiveDate(),
                locked.revision(), "effectiveDate");
        LocalDate expiryDate = restrictedDate(plan, "expiryDate", draft.expiryDate(),
                locked.revision(), "expiryDate");
        String changeReason = changeReason(plan, locked, draft);

        Currency currency = parseCurrency(submittedCurrency);
        var settings = currencies.reportCurrencies(context);
        Exchange local = exchange(currency, localCurrency, draft.localRate());
        Exchange report1 = exchange(currency, settings.report1(), draft.report1Rate());
        Exchange report2 = exchange(currency, settings.report2(), draft.report2Rate());

        var preparedLines = prepareLines(draft.lines(), lines, customers, currency, local, report1, report2);
        Totals purchase = totals(preparedLines, true);
        Totals sales = totals(preparedLines, false);
        var preparedSettlements = prepareSettlements(draft.settlements(), settlements, purchase, sales);

        return new PreparedRevision(agreementNo, type, blankToNull(draft.counterAgreementNo()),
                blankToNull(draft.agreementNature()), blankToNull(draft.tradeType()), blankToNull(draft.signingType()),
                text(draft.companyId()), text(draft.departmentId()),
                text(draft.staffId()), text(draft.accountingGroupId()),
                text(draft.counterpartyId()), text(draft.supplierId()), text(draft.customerId()),
                draft.signingDate(), blankToNull(draft.signingPlace()), blankToNull(draft.bidNo()),
                effectiveDate, expiryDate,
                currency == null ? null : currency.getCurrencyCode(), localCurrency,
                rate(currency, localCurrency, draft.localRate()),
                blank(settings.report1()) ? null : settings.report1(), rate(currency, settings.report1(), draft.report1Rate()),
                blank(settings.report2()) ? null : settings.report2(), rate(currency, settings.report2(), draft.report2Rate()),
                blankToNull(draft.commissionCurrency()), blankToNull(draft.commissionBasis()),
                commissionRate, text(commissionPartyId),
                blankToNull(draft.remark()), changeReason, preparedLines, preparedSettlements, terms, purchase, sales);
    }

    /**
     * 变更原因只属于变更草稿。新建修订不接受该字段，变更草稿按受限字段规则处理，
     * 提交变更审批时再由提交校验要求非空。
     */
    private static String changeReason(AccessPlan plan, LockedDraft locked, AgreementDraft draft) {
        boolean change = locked.head() != null && locked.head().pendingAction() == Agreement.Action.CHANGE;
        if (!change) {
            if (draft.changeReason() != null) {
                throw invalid("changeReason", "变更原因仅适用于变更草稿");
            }
            return null;
        }
        return restrictedText(plan, "changeReason", draft.changeReason(), locked.revision(), "changeReason");
    }

    /** 受限文本字段：提交值与原值不同即拒绝，未提交时保留原值，新建时提交即拒绝。 */
    private static String restrictedText(AccessPlan plan, String field, String submitted,
                                         Map<String, Object> current, String key) {
        if (!plan.fields().containsKey(field)) {
            return submitted;
        }
        Object original = current == null ? null : current.get(key);
        if (submitted != null && !submitted.equals(original)) {
            throw new AgreementRejection(403, "DATA_FIELD_WRITE_DENIED", field, "该字段受字段保护限制，不可修改");
        }
        return original == null ? null : original.toString();
    }

    /** 受限日期字段：比较按 ISO 业务日期文本进行，未提交时保留原值。 */
    private static LocalDate restrictedDate(AccessPlan plan, String field, LocalDate submitted,
                                            Map<String, Object> current, String key) {
        if (!plan.fields().containsKey(field)) {
            return submitted;
        }
        Object original = current == null ? null : current.get(key);
        if (submitted != null && !submitted.toString().equals(original == null ? null : original.toString())) {
            throw new AgreementRejection(403, "DATA_FIELD_WRITE_DENIED", field, "该字段受字段保护限制，不可修改");
        }
        return original == null ? null : LocalDate.parse(original.toString());
    }

    private AgreementRevision.Type resolveType(AccessPlan plan, LockedDraft locked, AgreementDraft draft) {
        if (locked.type() != null) {
            if (draft.agreementType() != null && !draft.agreementType().equals(locked.type().name())) {
                throw invalid("agreementType", "协议类型创建后不可修改");
            }
            requireUnchanged(plan, "agreementType", draft.agreementType(), locked.type().name());
            return locked.type();
        }
        requireUnchanged(plan, "agreementType", draft.agreementType(), null);
        if (draft.agreementType() == null || !TYPES.contains(draft.agreementType())) {
            throw new AgreementRejection(400, "AGREEMENT_TYPE_UNSUPPORTED", "agreementType", "协议类型不受支持");
        }
        return AgreementRevision.Type.valueOf(draft.agreementType());
    }

    private String resolveAgreementNo(AccessPlan plan, LockedDraft locked, AgreementDraft draft) {
        if (locked.agreementNo() != null) {
            if (draft.agreementNo() != null && !draft.agreementNo().equals(locked.agreementNo())) {
                throw invalid("agreementNo", "协议编号创建后不可修改");
            }
            requireUnchanged(plan, "agreementNo", draft.agreementNo(), locked.agreementNo());
            return locked.agreementNo();
        }
        requireUnchanged(plan, "agreementNo", draft.agreementNo(), null);
        try {
            AgreementRevision.requireAgreementNumber(draft.agreementNo());
        } catch (AgreementRevision.Invalid invalid) {
            throw rejection(invalid);
        }
        return draft.agreementNo();
    }

    /**
     * 不可变身份字段被配置为只读时，只允许原样回传或省略；新建时没有原值，提交即拒绝。
     * @param plan 本次写入的权威许可计划
     * @param field 受限字段键
     * @param submitted 客户端提交值
     * @param original 已锁定记录的原值，新建时为空
     */
    private static void requireUnchanged(AccessPlan plan, String field, String submitted, String original) {
        if (plan.fields().containsKey(field) && submitted != null && !submitted.equals(original)) {
            throw new AgreementRejection(403, "DATA_FIELD_WRITE_DENIED", field, "该字段受字段保护限制，不可修改");
        }
    }

    /** 受保护字段被主动提交时拒绝；未提交时保留原值，新建时为空。 */
    private static BigDecimal protectedRate(AccessPlan plan, BigDecimal submitted, Map<String, Object> current) {
        if (!plan.fields().containsKey("commissionRate")) {
            return submitted;
        }
        if (submitted != null) {
            throw new AgreementRejection(403, "DATA_FIELD_WRITE_DENIED", "commissionRate", "该字段受字段保护限制，不可提交");
        }
        Object original = current == null ? null : current.get("commissionRate");
        return original instanceof Number number ? new BigDecimal(number.toString()) : null;
    }

    /** 受保护字段被主动提交时拒绝；未提交时保留原值，新建时为空。 */
    private static UUID protectedParty(AccessPlan plan, UUID submitted, Map<String, Object> current) {
        if (!plan.fields().containsKey("commissionPartyId")) {
            return submitted;
        }
        if (submitted != null) {
            throw new AgreementRejection(403, "DATA_FIELD_WRITE_DENIED", "commissionPartyId", "该字段受字段保护限制，不可提交");
        }
        Object original = current == null ? null : current.get("commissionPartyId");
        return original == null ? null : UUID.fromString(String.valueOf(original));
    }

    private static void requireCommissionCurrency(String value) {
        if (!blank(value)) {
            parseCurrency(value);
        }
    }

    private static Currency parseCurrency(String value) {
        if (blank(value)) {
            return null;
        }
        if (!value.matches("[A-Z]{3}")) {
            throw invalid("currency", "币种须为 ISO 4217 三位代码");
        }
        try {
            return Currency.getInstance(value);
        } catch (IllegalArgumentException invalid) {
            throw invalid("currency", "币种须为 ISO 4217 三位代码");
        }
    }

    /** 同币种汇率由服务端固定为 1；未配置的目标币种不产生折算依据。 */
    private static Exchange exchange(Currency currency, String target, BigDecimal rate) {
        if (blank(target)) {
            return null;
        }
        Currency targetCurrency = parseCurrency(target);
        if (currency == null) {
            return new Exchange(targetCurrency, null);
        }
        return currency.equals(targetCurrency) ? new Exchange(targetCurrency, ONE) : new Exchange(targetCurrency, rate);
    }

    /** 持久化的汇率值：同币种固定为 1，原币未选择时为空，其余保留手工录入值。 */
    private static BigDecimal rate(Currency currency, String target, BigDecimal submitted) {
        if (blank(target) || currency == null) {
            return null;
        }
        return currency.equals(parseCurrency(target)) ? ONE : submitted;
    }

    private static void validateTextLengths(AgreementDraft draft) {
        try {
            AgreementRevision.requireLength(draft.counterAgreementNo(), 64, "counterAgreementNo");
            AgreementRevision.requireLength(draft.agreementNature(), 100, "agreementNature");
            AgreementRevision.requireLength(draft.tradeType(), 100, "tradeType");
            AgreementRevision.requireLength(draft.signingType(), 100, "signingType");
            AgreementRevision.requireLength(draft.signingPlace(), 200, "signingPlace");
            AgreementRevision.requireLength(draft.bidNo(), 64, "bidNo");
            AgreementRevision.requireLength(draft.commissionBasis(), 100, "commissionBasis");
            AgreementRevision.requireLength(draft.remark(), 1000, "remark");
            AgreementRevision.requireLength(draft.changeReason(), 500, "changeReason");
        } catch (AgreementRevision.Invalid invalid) {
            throw rejection(invalid);
        }
    }

    private void requireReferences(VerifiedTenantContext context, AgreementDraft draft, List<AgreementRevision.Line> lines) {
        Set<Key> keys = new LinkedHashSet<>();
        var unitPairs = new ArrayList<AgreementReferenceChecks.ProductUnit>();
        addKey(keys, ACTIVE_PARTNER, draft.counterpartyId());
        addKey(keys, ACTIVE_SUPPLIER, draft.supplierId());
        addKey(keys, ACTIVE_CUSTOMER, draft.customerId());
        addKey(keys, ACTIVE_CUSTOMER, draft.commissionPartyId());
        for (var line : lines) {
            addKey(keys, PRODUCT, line.productId());
            addKey(keys, PRODUCT_UNIT, line.unitId());
            if (line.productId() != null && line.unitId() != null) {
                unitPairs.add(new AgreementReferenceChecks.ProductUnit(line.productId(), line.unitId()));
            }
            addKey(keys, ACTIVE_CUSTOMER, line.customerOverride());
        }
        if (!keys.isEmpty()) {
            references.requireAvailable(context, List.copyOf(keys));
        }
        if (!unitPairs.isEmpty()) {
            references.requireCompatibleUnits(context, List.copyOf(unitPairs));
        }
        if (draft.accountingGroupId() != null) {
            references.requireSelectableAccountingGroup(context, draft.accountingGroupId(), draft.departmentId());
        }
    }

    private static void addKey(Set<Key> keys, String type, UUID id) {
        if (id != null) {
            keys.add(new Key(type, id.toString()));
        }
    }

    private static List<AgreementRevision.Line> toLines(List<LineInput> inputs) {
        var lines = new ArrayList<AgreementRevision.Line>(inputs.size());
        Set<UUID> lineKeys = new HashSet<>();
        for (int index = 0; index < inputs.size(); index++) {
            LineInput input = inputs.get(index);
            String field = "lines[" + index + "]";
            if (input == null) {
                throw invalid(field, "明细不能为空");
            }
            if (input.lineKey() != null && !lineKeys.add(input.lineKey())) {
                throw invalid(field + ".lineKey", "明细稳定标识在本修订内重复");
            }
            try {
                AgreementRevision.requireLength(input.remark(), 500, field + ".remark");
            } catch (AgreementRevision.Invalid invalid) {
                throw rejection(invalid);
            }
            lines.add(new AgreementRevision.Line(input.productId(), input.unitId(), input.quantity(),
                    input.customerId(), price(input.purchaseUnitPrice(), input.purchaseTaxRate()),
                    price(input.salesUnitPrice(), input.salesTaxRate())));
        }
        return List.copyOf(lines);
    }

    private static AgreementRevision.PriceTerms price(BigDecimal unitPrice, BigDecimal taxRate) {
        return unitPrice == null && taxRate == null ? null
                : new AgreementRevision.PriceTerms(unitPrice, taxRate);
    }

    private static List<AgreementRevision.Settlement> toSettlements(List<SettlementInput> inputs) {
        var settlements = new ArrayList<AgreementRevision.Settlement>(inputs.size());
        for (int index = 0; index < inputs.size(); index++) {
            SettlementInput input = inputs.get(index);
            String field = "settlements[" + index + "]";
            if (input == null || input.side() == null) {
                throw invalid(field + ".side", "结算侧必填");
            }
            AgreementRevision.Side side;
            try {
                side = AgreementRevision.Side.valueOf(input.side());
            } catch (IllegalArgumentException invalid) {
                throw invalid(field + ".side", "结算侧须为 PURCHASE 或 SALES");
            }
            try {
                AgreementRevision.requireLength(input.timing(), 100, field + ".timing");
                AgreementRevision.requireLength(input.paymentMethod(), 100, field + ".paymentMethod");
                AgreementRevision.requireLength(input.dueDateBasis(), 100, field + ".dueDateBasis");
                AgreementRevision.requireLength(input.remark(), 500, field + ".remark");
            } catch (AgreementRevision.Invalid invalid) {
                throw rejection(invalid);
            }
            settlements.add(new AgreementRevision.Settlement(side, input.timing(), input.paymentMethod(),
                    input.dueDateBasis(), input.termDays(), input.expectedDate(), input.ratio()));
        }
        return List.copyOf(settlements);
    }

    private static List<Term> toTerms(List<TermInput> inputs) {
        var terms = new ArrayList<Term>(inputs.size());
        for (int index = 0; index < inputs.size(); index++) {
            TermInput input = inputs.get(index);
            if (input == null || input.termLevel() == null) {
                throw invalid("terms[" + index + "].termLevel", "条款层级必填");
            }
            terms.add(new Term(input.termLevel(), input.termNo(), input.title(), input.content()));
        }
        return List.copyOf(terms);
    }

    private static List<AgreementRevision.LineCustomer> validate(AgreementRevision.Type type, AgreementDraft draft,
            List<AgreementRevision.Line> lines, List<AgreementRevision.Settlement> settlements) {
        var parties = new AgreementRevision.Parties(draft.counterpartyId(), draft.supplierId(), draft.customerId());
        try {
            return AgreementRevision.validateDraft(type, parties, draft.effectiveDate(), draft.expiryDate(),
                    lines, settlements);
        } catch (AgreementRevision.Invalid invalid) {
            throw rejection(invalid);
        }
    }

    private static List<Line> prepareLines(List<LineInput> inputs, List<AgreementRevision.Line> lines,
            List<AgreementRevision.LineCustomer> customers, Currency currency,
            Exchange local, Exchange report1, Exchange report2) {
        var prepared = new ArrayList<Line>(lines.size());
        for (int index = 0; index < lines.size(); index++) {
            var line = lines.get(index);
            var customer = customers.get(index);
            LineAmounts purchase = amounts(line.quantity(), line.purchase(), currency, local, report1, report2);
            LineAmounts sales = amounts(line.quantity(), line.sales(), currency, local, report1, report2);
            prepared.add(new Line(text(inputs.get(index).lineKey()), text(line.productId()), text(line.unitId()),
                    line.quantity(), text(customer.effectiveCustomerId()), customer.inheritsCustomer(),
                    price(line.purchase(), AgreementRevision.PriceTerms::unitPrice),
                    price(line.purchase(), AgreementRevision.PriceTerms::taxRate), purchase,
                    price(line.sales(), AgreementRevision.PriceTerms::unitPrice),
                    price(line.sales(), AgreementRevision.PriceTerms::taxRate), sales,
                    inputs.get(index).remark()));
        }
        return List.copyOf(prepared);
    }

    private static BigDecimal price(AgreementRevision.PriceTerms terms,
                                    java.util.function.Function<AgreementRevision.PriceTerms, BigDecimal> field) {
        return terms == null ? null : field.apply(terms);
    }

    private static LineAmounts amounts(BigDecimal quantity, AgreementRevision.PriceTerms terms, Currency currency,
                                       Exchange local, Exchange report1, Exchange report2) {
        if (terms == null) {
            return null;
        }
        if (currency == null) {
            return new LineAmounts(null, null, null, null, null, null, null);
        }
        try {
            return AgreementAmountRules.calculate(quantity, terms.unitPrice(), terms.taxRate(),
                    currency, local, report1, report2);
        } catch (IllegalArgumentException invalid) {
            throw invalid("lines", "明细金额超出允许范围");
        }
    }

    private static Totals totals(List<Line> lines, boolean purchase) {
        BigDecimal amount = null;
        BigDecimal local = null;
        BigDecimal report1 = null;
        BigDecimal report2 = null;
        for (var line : lines) {
            LineAmounts side = purchase ? line.purchase() : line.sales();
            if (side == null) {
                continue;
            }
            amount = sum(amount, side.gross());
            local = sum(local, side.local());
            report1 = sum(report1, side.report1());
            report2 = sum(report2, side.report2());
        }
        return amount == null && local == null && report1 == null && report2 == null
                ? Totals.empty() : new Totals(amount, local, report1, report2);
    }

    private static BigDecimal sum(BigDecimal total, BigDecimal value) {
        if (value == null) {
            return total;
        }
        return total == null ? value : total.add(value);
    }

    /**
     * 按侧分摊结算金额。比例合计为 1 时按顺序分摊并由末行吸收尾差；
     * 草稿阶段比例未配平的侧不产生金额，留待提交校验。
     */
    private static List<Settlement> prepareSettlements(List<SettlementInput> inputs,
                                                       List<AgreementRevision.Settlement> settlements,
                                                       Totals purchase, Totals sales) {
        var prepared = new ArrayList<Settlement>(settlements.size());
        for (int index = 0; index < settlements.size(); index++) {
            var settlement = settlements.get(index);
            Totals side = settlement.side() == AgreementRevision.Side.PURCHASE ? purchase : sales;
            var ratios = settlements.stream().filter(item -> item.side() == settlement.side())
                    .map(AgreementRevision.Settlement::ratio).toList();
            boolean complete = ratios.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                    .compareTo(BigDecimal.ONE) == 0;
            List<BigDecimal> amount = complete ? allocate(side.amount(), ratios) : null;
            List<BigDecimal> local = complete ? allocate(side.localAmount(), ratios) : null;
            List<BigDecimal> report1 = complete ? allocate(side.report1Amount(), ratios) : null;
            List<BigDecimal> report2 = complete ? allocate(side.report2Amount(), ratios) : null;
            int position = position(settlements, index);
            prepared.add(new Settlement(settlement.side(), settlement.timing(), settlement.paymentMethod(),
                    settlement.dueDateBasis(), settlement.termDays(), settlement.expectedDate(),
                    settlement.ratio(), at(amount, position), at(local, position),
                    at(report1, position), at(report2, position), inputs.get(index).remark()));
        }
        return List.copyOf(prepared);
    }

    /** 当前结算记录在同侧记录中的序号，金额分摊按同侧顺序对应。 */
    private static int position(List<AgreementRevision.Settlement> settlements, int index) {
        int position = 0;
        for (int cursor = 0; cursor < index; cursor++) {
            if (settlements.get(cursor).side() == settlements.get(index).side()) {
                position++;
            }
        }
        return position;
    }

    private static List<BigDecimal> allocate(BigDecimal total, List<BigDecimal> ratios) {
        if (total == null) {
            return null;
        }
        try {
            return AgreementAmountRules.allocateSettlement(total, ratios);
        } catch (IllegalArgumentException invalid) {
            throw invalid("settlements", "结算金额分摊超出允许范围");
        }
    }

    private static BigDecimal at(List<BigDecimal> values, int index) {
        return values == null ? null : values.get(index);
    }

    /** 持久化记录统一使用规范 UUID 文本，避免驱动按对象序列化标识。 */
    private static String text(UUID value) {
        return value == null ? null : value.toString();
    }

    private static String blankToNull(String value) {
        return blank(value) ? null : value.trim();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static AgreementRejection invalid(String field, String detail) {
        return new AgreementRejection(400, "AGREEMENT_INVALID", field, detail);
    }

    private static AgreementRejection rejection(AgreementRevision.Invalid invalid) {
        return new AgreementRejection(400, invalid.code(), invalid.field(), invalid.getMessage());
    }
}
