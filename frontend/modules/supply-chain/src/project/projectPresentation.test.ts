import { describe, expect, it } from "vitest";
import { parseElements, previewLineAmounts, projectStatusKey, projectStatusTone, toDraftInput } from "./index";

describe("trade project presentation helpers", () => {
  it("projects orthogonal status keys and tones", () => {
    expect(projectStatusKey({ id: "1", status: "DRAFT", approvalState: "SUBMITTED", pendingAction: "CREATE" })).toBe("SUBMITTED");
    expect(projectStatusKey({ id: "1", status: "EFFECTIVE", approvalState: "SUBMITTED", pendingAction: "TERMINATION" })).toBe("TERMINATING");
    expect(projectStatusKey({ id: "1", status: "EFFECTIVE", pendingAction: "CHANGE" })).toBe("CHANGING");
    expect(projectStatusTone("EFFECTIVE")).toBe("success");
    expect(projectStatusTone("EXPIRED")).toBe("danger");
    expect(projectStatusTone("SUBMITTED")).toBe("warning");
  });

  it("calculates dual-unit and 6-decimal tax line previews", () => {
    const res = previewLineAmounts({
      detailCategory: "PUR121",
      contractQty: 10,
      conversionRate: 2.5,
      taxPrice: 113,
      vatRate: 0.13
    });
    expect(res.standardQty).toBe(25);
    expect(res.taxAmt).toBe(1130);
    expect(res.vatAmt).toBe(130);
  });

  it("parses structured business elements safely", () => {
    expect(parseElements("DOMESTIC_PURCHASE, DELEGATION_IMPORT_PURCHASE, UNKNOWN"))
      .toEqual(["DOMESTIC_PURCHASE", "DELEGATION_IMPORT_PURCHASE"]);
  });

  it("converts detail snapshot to draft input preserving lines", () => {
    const draft = toDraftInput({
      header: { id: "p1", projectNo: "PRJ-1", projectKind: "SALE_FOR_BUY" },
      working: {
        header: {
          id: "r1",
          projectName: "测试",
          companyId: "c1",
          departmentId: "d1",
          staffId: "s1",
          businessElements: "DOMESTIC_PURCHASE,DOMESTIC_SALE",
          currency: "CNY",
          localRate: 1
        },
        purLines: [{ id: "l1", lineKey: "k1", detailCategory: "PUR110", productId: "prod1", contractUnitId: "u1", contractQty: 5, taxPrice: 10, vatRate: 0.13 }],
        saleLines: []
      }
    }, "SALE_FOR_BUY");
    expect(draft.projectNo).toBe("PRJ-1");
    expect(draft.businessElements).toEqual(["DOMESTIC_PURCHASE", "DOMESTIC_SALE"]);
    expect(draft.purLines).toHaveLength(1);
    expect(draft.purLines[0].lineKey).toBe("k1");
    expect(draft.purLines[0].contractQty).toBe(5);
  });
});
