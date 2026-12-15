package com.appnexus.supplychain.agreement.domain;

import static com.appnexus.supplychain.agreement.domain.Agreement.Action.CHANGE;
import static com.appnexus.supplychain.agreement.domain.Agreement.Action.CREATE;
import static com.appnexus.supplychain.agreement.domain.Agreement.ApprovalState.APPROVED;
import static com.appnexus.supplychain.agreement.domain.Agreement.ApprovalState.REJECTED;
import static com.appnexus.supplychain.agreement.domain.Agreement.ApprovalState.WITHDRAWN;
import static com.appnexus.supplychain.agreement.domain.AgreementRevision.Side.PURCHASE;
import static com.appnexus.supplychain.agreement.domain.AgreementRevision.Side.SALES;
import static com.appnexus.supplychain.agreement.domain.AgreementRevision.Type.TRIPARTITE;
import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 验证修订状态和双侧价格的规则，数据库事务及授权由集成验收覆盖。 */
class AgreementDomainTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final UUID PRODUCT = UUID.randomUUID();
    private static final UUID UNIT = UUID.randomUUID();
    private static final UUID SUPPLIER = UUID.randomUUID();
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID OVERRIDE = UUID.randomUUID();
    private static final Currency CNY = Currency.getInstance("CNY");
    private static final AgreementAmountRules.Exchange LOCAL = new AgreementAmountRules.Exchange(CNY, null);

    @Test
    void rejectedDraftCanBeEditedAndOldApprovalBasisIsRejected() {
        UUID revision = UUID.randomUUID();
        var first = Agreement.draft(revision).submit(0, CREATE);
        assertThrows(Agreement.Conflict.class, () -> first.save(first.version()));
        assertThrows(Agreement.Conflict.class, () -> first.requireDeletable(first.version()));
        var rejected = first.completeApproval(first.version(), REJECTED, TODAY, TODAY);
        rejected.requireDeletable(rejected.version());
        var edited = rejected.save(rejected.version());
        var retry = edited.submit(edited.version(), CREATE);
        assertEquals(2, retry.approvalRound());
        assertEquals("AGREEMENT_VERSION_CONFLICT", assertThrows(Agreement.Conflict.class,
                () -> retry.completeApproval(first.version(), APPROVED, TODAY, TODAY)).code());
        var approved = retry.completeApproval(retry.version(), APPROVED, TODAY, TODAY);
        assertEquals(revision, approved.currentRevisionId());
        assertNull(approved.workingRevisionId());
        assertEquals(1, approved.revisionNo());
    }

    @Test
    void changeCanRenewExpiredAgreementAndApprovalPreventsConcurrentExpiry() {
        var initial = effective();
        var working = UUID.randomUUID();
        var change = initial.startChange(initial.version(), working);
        assertSame(change, change.expire(TODAY, TODAY));
        var pending = change.submit(change.version(), CHANGE);
        assertSame(pending, pending.expire(TODAY.plusDays(1), TODAY));
        assertThrows(Agreement.Conflict.class, () -> pending.discardChange(pending.version()));
        var withdrawn = pending.completeApproval(pending.version(), WITHDRAWN, TODAY, TODAY);
        var expired = withdrawn.expire(TODAY.plusDays(1), TODAY);
        assertEquals(Agreement.Status.EXPIRED, expired.status());
        assertEquals(working, expired.workingRevisionId());
        assertEquals(initial.currentRevisionId(), expired.currentRevisionId());
        var renewed = expired.submit(expired.version(), CHANGE);
        var result = renewed.completeApproval(renewed.version(), APPROVED, TODAY.plusDays(1), TODAY.plusDays(1));
        assertEquals(Agreement.Status.EFFECTIVE, result.status());
        assertEquals(working, result.currentRevisionId());
        assertEquals(2, result.revisionNo());
    }

    @Test
    void terminationAppliesAnExclusiveReferenceDateAndPreventsRenewal() {
        var initial = effective();
        LocalDate date = TODAY.plusDays(1);
        assertThrows(IllegalArgumentException.class, () -> initial.terminate(initial.version(),
                TODAY.minusDays(1), "终止", TODAY, date));
        var pending = initial.terminate(initial.version(), date, "终止", TODAY, date);
        assertEquals("AGREEMENT_CHANGE_IN_PROGRESS", assertThrows(Agreement.Conflict.class,
                () -> pending.startChange(pending.version(), UUID.randomUUID())).code());
        var rejected = pending.completeApproval(pending.version(), REJECTED, TODAY, date);
        assertNull(rejected.terminationDate());
        assertNull(rejected.terminationReason());
        var retry = rejected.terminate(rejected.version(), date, "终止", TODAY, date);
        var terminated = retry.completeApproval(retry.version(), APPROVED, TODAY, date);
        assertTrue(terminated.effectiveOn(TODAY, TODAY, date));
        assertFalse(terminated.effectiveOn(date, TODAY, date));
        assertEquals("AGREEMENT_RENEWAL_NOT_ALLOWED", assertThrows(Agreement.Conflict.class,
                () -> terminated.startChange(terminated.version(), UUID.randomUUID())).code());
    }

    @Test
    void inheritedCustomerIsRecomputedAndAnExplicitDefaultWouldDuplicateIt() {
        var lines = List.of(line(null), line(OVERRIDE));
        var result = AgreementRevision.validateDraft(TRIPARTITE, parties(CUSTOMER), TODAY, TODAY,
                lines, List.of());
        assertEquals(List.of(new AgreementRevision.LineCustomer(CUSTOMER, true),
                new AgreementRevision.LineCustomer(OVERRIDE, false)), result);
        assertEquals("lines[1].productId", assertThrows(AgreementRevision.Invalid.class,
                () -> AgreementRevision.validateDraft(TRIPARTITE, parties(OVERRIDE), TODAY, TODAY,
                        lines, List.of())).field());
        assertThrows(AgreementRevision.Invalid.class,
                () -> AgreementRevision.validateDraft(TRIPARTITE, parties(CUSTOMER), TODAY, TODAY,
                        List.of(line(null), line(CUSTOMER)), List.of()));
    }

    @Test
    void submissionChecksEveryApplicableSideAndEveryConfiguredRate() {
        var purchaseOnly = new AgreementRevision.Line(PRODUCT, UNIT, BigDecimal.ONE, null, price("100"), null);
        assertEquals("lines[0].sales", assertThrows(AgreementRevision.Invalid.class,
                () -> AgreementRevision.validateDraft(TRIPARTITE, parties(CUSTOMER), TODAY, TODAY,
                        List.of(purchaseOnly), List.of())).field());
        var lines = List.of(line(null));
        var half = List.of(settlement(PURCHASE, "0.5"), settlement(SALES, "0.5"));
        var complete = List.of(settlement(PURCHASE, "1"), settlement(SALES, "1"));
        var report = new AgreementAmountRules.Exchange(Currency.getInstance("USD"), null);
        assertEquals("AGREEMENT_SETTLEMENT_MISMATCH", assertThrows(AgreementRevision.Invalid.class,
                () -> AgreementRevision.validateSubmission(TRIPARTITE, TODAY, TODAY, CNY, LOCAL, null, null,
                        lines, half, false, null)).code());
        assertEquals("AGREEMENT_RATE_REQUIRED", assertThrows(AgreementRevision.Invalid.class,
                () -> AgreementRevision.validateSubmission(TRIPARTITE, TODAY, TODAY, CNY, LOCAL, report, null,
                        lines, complete, false, null)).code());
        assertDoesNotThrow(() -> AgreementRevision.validateSubmission(TRIPARTITE, TODAY, TODAY, CNY, LOCAL,
                null, null, lines, complete, true, "续期"));
    }

    @Test
    void purchaseAndSalesSettleSeparatelyWithTailDifferenceOnTheirOwnFinalRows() {
        var lines = List.of(line(null));
        var settlements = List.of(settlement(PURCHASE, "0.3333"), settlement(SALES, "0.5"),
                settlement(PURCHASE, "0.3333"), settlement(PURCHASE, "0.3334"), settlement(SALES, "0.5"));
        var purchase = AgreementPricing.calculate(PURCHASE, lines, settlements, CNY, LOCAL, null, null);
        var sales = AgreementPricing.calculate(SALES, lines, settlements, CNY, LOCAL, null, null);
        assertEquals(new BigDecimal("100.00"), purchase.total().original());
        assertEquals(new BigDecimal("120.00"), sales.total().original());
        assertEquals(List.of("33.33", "33.33", "33.34"), purchase.settlements().stream()
                .map(value -> value.original().toPlainString()).toList());
        assertEquals(List.of("60.00", "60.00"), sales.settlements().stream()
                .map(value -> value.original().toPlainString()).toList());
    }

    private static Agreement effective() {
        var pending = Agreement.draft(UUID.randomUUID()).submit(0, CREATE);
        return pending.completeApproval(pending.version(), APPROVED, TODAY, TODAY);
    }

    private static AgreementRevision.Parties parties(UUID customer) {
        return new AgreementRevision.Parties(customer, SUPPLIER, customer);
    }

    private static AgreementRevision.Line line(UUID customer) {
        return new AgreementRevision.Line(PRODUCT, UNIT, BigDecimal.ONE, customer, price("100"), price("120"));
    }

    private static AgreementRevision.PriceTerms price(String amount) {
        return new AgreementRevision.PriceTerms(new BigDecimal(amount), BigDecimal.ZERO);
    }

    private static AgreementRevision.Settlement settlement(AgreementRevision.Side side, String ratio) {
        return new AgreementRevision.Settlement(side, "BEFORE_DELIVERY", "WIRE_TRANSFER",
                "FIXED_DATE", null, TODAY, new BigDecimal(ratio));
    }
}
