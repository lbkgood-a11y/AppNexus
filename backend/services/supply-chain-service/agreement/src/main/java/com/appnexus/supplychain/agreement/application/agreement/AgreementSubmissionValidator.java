package com.appnexus.supplychain.agreement.application.agreement;

import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_CUSTOMER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_PARTNER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_SUPPLIER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.PRODUCT;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.PRODUCT_UNIT;

import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.agreement.api.agreement.AgreementRejection;
import com.appnexus.supplychain.agreement.application.agreement.AgreementLifecycle.Submission;
import com.appnexus.supplychain.agreement.domain.Agreement;
import com.appnexus.supplychain.agreement.domain.AgreementAmountRules.Exchange;
import com.appnexus.supplychain.agreement.domain.AgreementRevision;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 提交审批前的复核。草稿保存只保证结构合法，提交时按已锁定的工作修订重新核对引用资格、
 * 组织与人员归属、字典值和提交必填条件；任何一项不满足都不得产生审批轮次或流程实例。
 */
public final class AgreementSubmissionValidator {
    private static final String NATURE = "supply_agreement_nature";
    private static final String TRADE = "supply_trade_type";
    private static final String SIGNING = "supply_signing_type";
    private static final String COMMISSION = "supply_commission_basis";
    private static final String TIMING = "supply_settlement_timing";
    private static final String PAYMENT = "supply_payment_method";
    private static final String DUE_BASIS = "supply_due_date_basis";

    private final AgreementReferenceChecks references;
    private final AgreementOrganizationChecks organizations;
    private final AgreementDictionaryChecks dictionaries;

    /**
     * @param references 引用资格的批量校验端口
     * @param organizations 组织归属与法人本币校验端口
     * @param dictionaries 字典值启用状态校验端口
     */
    public AgreementSubmissionValidator(AgreementReferenceChecks references,
                                        AgreementOrganizationChecks organizations,
                                        AgreementDictionaryChecks dictionaries) {
        this.references = references;
        this.organizations = organizations;
        this.dictionaries = dictionaries;
    }

    /**
     * @param context 安全边界验证的租户成员
     * @param submission 已锁定的工作修订内容
     * @throws AgreementRejection 引用不可用、字典值停用或提交必填条件不满足
     */
    public void validate(VerifiedTenantContext context, Submission submission) {
        Map<String, Object> revision = submission.revision();
        var lines = toLines(submission.lines());
        var settlements = toSettlements(submission.settlements());
        requireReferences(context, revision, lines);
        String currentLocalCurrency = organizations.requireLegalEntityCurrency(context, uuid(revision.get("companyId")),
                uuid(revision.get("departmentId")), uuid(revision.get("staffId")));
        if (!currentLocalCurrency.equals(text(revision.get("localCurrency")))) {
            throw new AgreementRejection(400, "AGREEMENT_INVALID", "localRate",
                    "法人组织本币已变更，请重新保存草稿并确认本币汇率后再提交");
        }
        requireDictionaries(context, revision, settlements);

        boolean change = submission.head().pendingAction() == Agreement.Action.CHANGE;
        try {
            var parties = new AgreementRevision.Parties(uuid(revision.get("counterpartyId")),
                    uuid(revision.get("supplierId")), uuid(revision.get("customerId")));
            LocalDate effectiveDate = date(revision.get("effectiveDate"));
            LocalDate expiryDate = date(revision.get("expiryDate"));
            AgreementRevision.validateDraft(submission.type(), parties, effectiveDate, expiryDate,
                    lines, settlements);
            Currency currency = currency(revision.get("currency"));
            AgreementRevision.validateSubmission(submission.type(), effectiveDate, expiryDate, currency,
                    exchange(currency, revision.get("localCurrency"), revision.get("localRate")),
                    exchange(currency, revision.get("report1Currency"), revision.get("report1Rate")),
                    exchange(currency, revision.get("report2Currency"), revision.get("report2Rate")),
                    lines, settlements, change, text(revision.get("changeReason")));
        } catch (AgreementRevision.Invalid invalid) {
            throw new AgreementRejection(400, invalid.code(), invalid.field(), invalid.getMessage());
        }
    }

    private void requireReferences(VerifiedTenantContext context, Map<String, Object> revision,
                                   List<AgreementRevision.Line> lines) {
        Set<Key> keys = new LinkedHashSet<>();
        addKey(keys, ACTIVE_PARTNER, uuid(revision.get("counterpartyId")));
        addKey(keys, ACTIVE_SUPPLIER, uuid(revision.get("supplierId")));
        addKey(keys, ACTIVE_CUSTOMER, uuid(revision.get("customerId")));
        addKey(keys, ACTIVE_CUSTOMER, uuid(revision.get("commissionPartyId")));
        var unitPairs = new ArrayList<AgreementReferenceChecks.ProductUnit>();
        for (var line : lines) {
            addKey(keys, PRODUCT, line.productId());
            addKey(keys, PRODUCT_UNIT, line.unitId());
            if (line.productId() != null && line.unitId() != null) {
                unitPairs.add(new AgreementReferenceChecks.ProductUnit(line.productId(), line.unitId()));
            }
        }
        for (var customer : overriddenCustomers(lines)) {
            addKey(keys, ACTIVE_CUSTOMER, customer);
        }
        if (!keys.isEmpty()) {
            references.requireAvailable(context, List.copyOf(keys));
        }
        if (!unitPairs.isEmpty()) {
            references.requireCompatibleUnits(context, List.copyOf(unitPairs));
        }
        UUID accountingGroupId = uuid(revision.get("accountingGroupId"));
        if (accountingGroupId != null) {
            references.requireSelectableAccountingGroup(context, accountingGroupId, uuid(revision.get("departmentId")));
        }
    }

    /** 三方明细的有效客户已随明细持久化，提交时按该客户复核其仍为可用客户。 */
    private List<UUID> overriddenCustomers(List<AgreementRevision.Line> lines) {
        List<UUID> customers = new ArrayList<>();
        for (var line : lines) {
            if (line.customerOverride() != null) {
                customers.add(line.customerOverride());
            }
        }
        return customers;
    }

    private void requireDictionaries(VerifiedTenantContext context, Map<String, Object> revision,
                                     List<AgreementRevision.Settlement> settlements) {
        dictionaries.requireEnabled(context, NATURE, values(text(revision.get("agreementNature"))));
        dictionaries.requireEnabled(context, TRADE, values(text(revision.get("tradeType"))));
        dictionaries.requireEnabled(context, SIGNING, values(text(revision.get("signingType"))));
        dictionaries.requireEnabled(context, COMMISSION, values(text(revision.get("commissionBasis"))));
        dictionaries.requireEnabled(context, TIMING,
                settlements.stream().map(AgreementRevision.Settlement::timing).filter(java.util.Objects::nonNull).toList());
        dictionaries.requireEnabled(context, PAYMENT,
                settlements.stream().map(AgreementRevision.Settlement::paymentMethod).filter(java.util.Objects::nonNull).toList());
        dictionaries.requireEnabled(context, DUE_BASIS,
                settlements.stream().map(AgreementRevision.Settlement::dueDateBasis).filter(java.util.Objects::nonNull).toList());
    }

    private static List<String> values(String value) {
        return value == null ? List.of() : List.of(value);
    }

    private static List<AgreementRevision.Line> toLines(List<Map<String, Object>> rows) {
        List<AgreementRevision.Line> lines = new ArrayList<>(rows.size());
        for (var row : rows) {
            boolean inherits = Boolean.TRUE.equals(row.get("inheritsCustomer"));
            lines.add(new AgreementRevision.Line(uuid(row.get("productId")), uuid(row.get("unitId")),
                    decimal(row.get("quantity")), inherits ? null : uuid(row.get("customerId")),
                    price(row.get("purchaseUnitPrice"), row.get("purchaseTaxRate")),
                    price(row.get("salesUnitPrice"), row.get("salesTaxRate"))));
        }
        return List.copyOf(lines);
    }

    private static List<AgreementRevision.Settlement> toSettlements(List<Map<String, Object>> rows) {
        List<AgreementRevision.Settlement> settlements = new ArrayList<>(rows.size());
        for (var row : rows) {
            settlements.add(new AgreementRevision.Settlement(
                    AgreementRevision.Side.valueOf((String) row.get("side")),
                    text(row.get("timing")), text(row.get("paymentMethod")), text(row.get("dueDateBasis")),
                    row.get("termDays") == null ? null : ((Number) row.get("termDays")).intValue(),
                    date(row.get("expectedDate")), decimal(row.get("ratio"))));
        }
        return List.copyOf(settlements);
    }

    private static AgreementRevision.PriceTerms price(Object unitPrice, Object taxRate) {
        return unitPrice == null && taxRate == null ? null
                : new AgreementRevision.PriceTerms(decimal(unitPrice), decimal(taxRate));
    }

    /** 未配置目标币种时不产生折算依据；原币缺失时由提交校验报告原币必填。 */
    private static Exchange exchange(Currency currency, Object target, Object rate) {
        if (currency == null || target == null) {
            return null;
        }
        return new Exchange(Currency.getInstance(target.toString()), decimal(rate));
    }

    private static Currency currency(Object value) {
        return value == null ? null : Currency.getInstance(value.toString());
    }

    private static void addKey(Set<Key> keys, String type, UUID id) {
        if (id != null) {
            keys.add(new Key(type, id.toString()));
        }
    }

    private static UUID uuid(Object value) {
        return value == null ? null : UUID.fromString(value.toString());
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString();
        return text.isBlank() ? null : text;
    }

    private static LocalDate date(Object value) {
        return value == null ? null : LocalDate.parse(value.toString());
    }

    private static BigDecimal decimal(Object value) {
        return value == null ? null : new BigDecimal(value.toString());
    }
}
