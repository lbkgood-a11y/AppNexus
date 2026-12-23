package com.appnexus.supplychain.project.domain.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.appnexus.supplychain.project.domain.project.TradeProject.Action;
import com.appnexus.supplychain.project.domain.project.TradeProject.ApprovalState;
import com.appnexus.supplychain.project.domain.project.TradeProject.Conflict;
import com.appnexus.supplychain.project.domain.project.TradeProject.Status;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules.CalculatedLine;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules.Rates;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 覆盖业务项目纯领域规则：精度、佣金、FOB/CIF、业务要素、父子防环与正交状态机。 */
class TradeProjectDomainTest {

    @Test
    void calculatesDualUnitSixDecimalTaxCommissionAndManualReportCurrencies() {
        Rates rates = new Rates("USD", "CNY", new BigDecimal("7.123456"),
                "USD", new BigDecimal("99"),
                "EUR", new BigDecimal("0.920000")).normalize();
        assertEquals(new BigDecimal("1.000000"), rates.report1Rate());

        CalculatedLine line = TradeProjectAmountRules.calculateLine(
                new BigDecimal("10"),
                new BigDecimal("2.5"),
                new BigDecimal("113"),
                new BigDecimal("0.130000"),
                new BigDecimal("0.015000"),
                new BigDecimal("0.005000"),
                new BigDecimal("1000"),
                new BigDecimal("1100"),
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31),
                rates);

        assertEquals(new BigDecimal("25.000000"), line.standardQty());
        assertEquals(new BigDecimal("1130.00"), line.taxAmt());
        assertEquals(new BigDecimal("1000.00"), line.netAmt());
        assertEquals(new BigDecimal("130.00"), line.vatAmt());
        assertEquals(new BigDecimal("100.000000"), line.netPrice());
        assertEquals(new BigDecimal("0.130000"), line.vatRate());
        assertEquals(new BigDecimal("8049.51"), line.stdAmt());
        assertEquals(new BigDecimal("1130.00"), line.report1Amt());
        assertEquals(new BigDecimal("1039.60"), line.report2Amt());
        assertEquals(new BigDecimal("16.95"), line.brightCmsAmt());
        assertEquals(new BigDecimal("5.65"), line.darkCmsAmt());
        assertEquals(new BigDecimal("7123.46"), line.fobLocalAmt());
        assertEquals(new BigDecimal("1012.00"), line.cifReport2Amt());
    }

    @Test
    void validatesBusinessElementsIncludingPur121WithoutDeletingLines() {
        var elements = Set.of(ProjectElement.DELEGATION_IMPORT_PURCHASE, ProjectElement.EXPORT_SALE);
        String missingPur = TradeProjectAmountRules.missingElementLines(
                elements, List.of(ProjectDetailCategory.PUR110), List.of(ProjectDetailCategory.SALE120));
        assertNotNull(missingPur);
        assertTrue(missingPur.contains("PUR121"));

        String ok = TradeProjectAmountRules.missingElementLines(
                elements, List.of(ProjectDetailCategory.PUR121), List.of(ProjectDetailCategory.SALE120));
        assertNull(ok);
        assertEquals(ProjectDetailCategory.SALE120, ProjectDetailCategory.PUR121.defaultSaleCategory());
        assertEquals(ProjectDetailCategory.SALE110, ProjectDetailCategory.PUR110.defaultSaleCategory());
    }

    @Test
    void detectsSelfAndIndirectParentCycles() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        assertTrue(TradeProjectAmountRules.formsParentCycle(a, a, List.of()));
        assertTrue(TradeProjectAmountRules.formsParentCycle(a, b, List.of(b, c, a)));
        assertFalse(TradeProjectAmountRules.formsParentCycle(a, b, List.of(b, c)));
        assertFalse(TradeProjectAmountRules.formsParentCycle(a, null, List.of()));
    }

    @Test
    void enforcesOrthogonalLifecycleForDraftSubmitChangeCompleteReopenExpireTerminate() {
        UUID id = UUID.randomUUID();
        UUID rev1 = UUID.randomUUID();
        UUID rev2 = UUID.randomUUID();
        LocalDate today = LocalDate.of(2026, 12, 23);
        LocalDate expiry = LocalDate.of(2026, 12, 31);

        TradeProject draft = TradeProject.draft(id, rev1);
        draft.assertDeletable(0);

        TradeProject submitted = draft.submit(0, Action.CREATE);
        assertEquals(ApprovalState.SUBMITTED, submitted.approvalState());
        assertThrows(Conflict.class, () -> submitted.assertDeletable(1));

        TradeProject effective = submitted.completeApproval(1, ApprovalState.APPROVED, today, expiry);
        assertEquals(Status.EFFECTIVE, effective.status());
        assertEquals(1, effective.revisionNo());
        assertNull(effective.workingRevisionId());
        assertThrows(Conflict.class, () -> effective.assertDeletable(2));

        TradeProject changing = effective.startChange(2, rev2);
        assertEquals(Action.CHANGE, changing.pendingAction());
        assertEquals(rev2, changing.workingRevisionId());
        assertThrows(Conflict.class, () -> changing.complete(3));

        TradeProject discarded = changing.discardChange(3);
        assertEquals(Action.NONE, discarded.pendingAction());
        assertNull(discarded.workingRevisionId());

        TradeProject completed = discarded.complete(4);
        assertEquals(Status.COMPLETED, completed.status());

        TradeProject reopened = completed.reopen(5, today, expiry);
        assertEquals(Status.EFFECTIVE, reopened.status());

        TradeProject expired = reopened.expire(LocalDate.of(2027, 1, 1), expiry);
        assertEquals(Status.EXPIRED, expired.status());

        TradeProject terminating = reopened.terminate(6, LocalDate.of(2026, 12, 25), "业务结束", today, expiry);
        assertEquals(Action.TERMINATION, terminating.pendingAction());
        TradeProject terminated = terminating.completeApproval(7, ApprovalState.APPROVED, today, expiry);
        assertEquals(Status.TERMINATED, terminated.status());
        assertThrows(Conflict.class, () -> terminated.startChange(8, UUID.randomUUID()));
    }

    @Test
    void rejectsInvalidLineDateAndNegativeRates() {
        Rates rates = new Rates("CNY", "CNY", BigDecimal.ONE, null, null, null, null).normalize();
        assertThrows(IllegalArgumentException.class, () -> TradeProjectAmountRules.calculateLine(
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ZERO,
                null, null, null, null,
                LocalDate.of(2026, 6, 1), LocalDate.of(2026, 5, 1), rates));
        assertThrows(IllegalArgumentException.class, () ->
                new Rates("USD", "CNY", new BigDecimal("-1"), null, null, null, null).normalize());
    }
}
