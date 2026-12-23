package com.appnexus.supplychain.project.application.project;

import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_CUSTOMER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_PARTNER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.ACTIVE_SUPPLIER;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.PRODUCT;
import static com.appnexus.masterdata.api.masterdata.MasterDataReferenceNames.PRODUCT_UNIT;

import com.appnexus.contracts.operation.ReferenceNames.Key;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import com.appnexus.supplychain.project.api.project.ProjectData.ProjectDraft;
import com.appnexus.supplychain.project.api.project.ProjectData.PurLineInput;
import com.appnexus.supplychain.project.api.project.ProjectData.SaleLineInput;
import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.PreparedProjectRevision.PreparedLine;
import com.appnexus.supplychain.project.application.project.ProjectReferenceChecks.ProductUnit;
import com.appnexus.supplychain.project.domain.project.ProjectDetailCategory;
import com.appnexus.supplychain.project.domain.project.ProjectElement;
import com.appnexus.supplychain.project.domain.project.ProjectKind;
import com.appnexus.supplychain.project.domain.project.ProjectMode;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules.CalculatedLine;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules.Rates;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 业务项目草稿预处理：校验基础格式、业务要素、父子引用、法人本币快照与主数据引用，
 * 并按 Q10 精度统一重算全部数量、金额、税额、明暗佣与 FOB/CIF 折算额。
 */
public final class ProjectDraftPreparation {
    private static final int MAX_LINES = 2000;
    private static final String TRADE_TYPE_DICT = "supply_trade_type";

    private final ProjectOrganizationChecks organizations;
    private final ProjectReferenceChecks references;
    private final ProjectDictionaryChecks dictionaries;

    /**
     * @param organizations 法人组织本币校验与快照端口
     * @param references 主数据/单位/核算组引用校验端口
     * @param dictionaries 平台字典校验端口
     */
    public ProjectDraftPreparation(ProjectOrganizationChecks organizations,
                                   ProjectReferenceChecks references,
                                   ProjectDictionaryChecks dictionaries) {
        this.organizations = organizations;
        this.references = references;
        this.dictionaries = dictionaries;
    }

    /**
     * 校验并计算完整草稿。
     *
     * @param context 可信租户成员
     * @param draft 外部草稿输入
     * @param creating true 为新建（校验 projectNo/projectKind），false 为编辑
     * @return 经校验和重算的修订快照
     */
    public PreparedProjectRevision prepare(VerifiedTenantContext context, ProjectDraft draft, boolean creating) {
        if (draft == null) {
            throw invalid("draft", "项目内容不能为空");
        }
        String projectNo = trimToNull(draft.projectNo());
        ProjectKind projectKind = parseEnum(draft.projectKind(), ProjectKind.class, "projectKind", "项目形态不合法");
        if (creating) {
            if (projectNo == null || projectNo.length() > 64) {
                throw invalid("projectNo", "项目编号必填且不超过 64 字符");
            }
            if (projectKind == null) {
                throw invalid("projectKind", "项目形态必填（SALE_FOR_BUY 或 BUY_FOR_SALE）");
            }
        }
        String projectName = trimToNull(draft.projectName());
        if (projectName == null || projectName.length() > 200) {
            throw invalid("projectName", "项目名称必填且不超过 200 字符");
        }
        if (draft.companyId() == null) {
            throw invalid("companyId", "法人组织必填");
        }
        if (draft.departmentId() == null) {
            throw invalid("departmentId", "业务部门必填");
        }
        if (draft.staffId() == null) {
            throw invalid("staffId", "业务员必填");
        }
        if (draft.effectiveDate() != null && draft.expiryDate() != null
                && draft.expiryDate().isBefore(draft.effectiveDate())) {
            throw invalid("expiryDate", "失效日期不能早于生效日期");
        }
        String remark = trimToNull(draft.remark());
        if (remark != null && remark.length() > 1000) {
            throw invalid("remark", "备注不能超过 1000 字符");
        }
        String changeReason = trimToNull(draft.changeReason());
        if (changeReason != null && changeReason.length() > 500) {
            throw invalid("changeReason", "变更原因不能超过 500 字符");
        }
        String busiType = trimToNull(draft.busiType());
        if (busiType != null && busiType.length() > 100) {
            throw invalid("busiType", "业务类型编码不能超过 100 字符");
        }
        String tradeType = trimToNull(draft.tradeType());
        dictionaries.requireEnabled(context, TRADE_TYPE_DICT, tradeType, "tradeType");

        ProjectMode projectMode = parseEnum(draft.projectMode(), ProjectMode.class, "projectMode", "业务模式不合法");
        Set<ProjectElement> elements;
        try {
            elements = ProjectElement.fromCodes(draft.businessElements());
        } catch (IllegalArgumentException ex) {
            throw invalid("businessElements", "包含未知的业务要素编码");
        }

        // 法人本币快照来自组织主数据，部门与业务员归属经组织/人员公开端口校验；报告币 1/2 按 Q11 由项目人工录入。
        String localCurrency = organizations.requireLegalEntityCurrency(
                context, draft.companyId(), draft.departmentId(), draft.staffId());
        Rates rates;
        try {
            rates = new Rates(draft.currency(), localCurrency, draft.localRate(),
                    draft.report1Currency(), draft.report1Rate(),
                    draft.report2Currency(), draft.report2Rate()).normalize();
        } catch (IllegalArgumentException ex) {
            throw invalid("currency", ex.getMessage());
        }

        List<PurLineInput> rawPur = draft.purLines();
        List<SaleLineInput> rawSale = draft.saleLines();
        if (rawPur.size() > MAX_LINES) {
            throw invalid("purLines", "采购明细最多支持 " + MAX_LINES + " 条");
        }
        if (rawSale.size() > MAX_LINES) {
            throw invalid("saleLines", "销售明细最多支持 " + MAX_LINES + " 条");
        }

        Set<Key> refKeys = new LinkedHashSet<>();
        if (draft.customerId() != null) {
            refKeys.add(new Key(ACTIVE_CUSTOMER, draft.customerId().toString()));
        }
        if (draft.supplierId() != null) {
            refKeys.add(new Key(ACTIVE_SUPPLIER, draft.supplierId().toString()));
        }
        if (draft.trusterId() != null) {
            refKeys.add(new Key(ACTIVE_PARTNER, draft.trusterId().toString()));
        }
        List<ProductUnit> unitPairs = new ArrayList<>();

        List<PreparedLine> purLines = new ArrayList<>(rawPur.size());
        List<CalculatedLine> purCalc = new ArrayList<>(rawPur.size());
        Set<UUID> usedPurKeys = new LinkedHashSet<>();
        for (int i = 0; i < rawPur.size(); i++) {
            PurLineInput line = rawPur.get(i);
            PreparedLine prepared = prepareLine("purLines[" + i + "]", i + 1, true,
                    line.lineKey(), line.detailCategory(), line.linkedSaleLineKey(),
                    line.productId(), line.hsCode(), line.isSample(), line.expectDeliveryDate(),
                    line.contractQty(), line.contractUnitId(), line.standardUnitId(), line.conversionRate(),
                    line.taxPrice(), line.vatRate(), line.brightCmsRate(), line.darkCmsRate(),
                    line.fobAmt(), line.cifAmt(), line.batchNo(), line.produceDate(), line.invalidDate(),
                    line.remark(), rates, refKeys, unitPairs, usedPurKeys);
            purLines.add(prepared);
            purCalc.add(prepared.amounts());
        }

        List<PreparedLine> saleLines = new ArrayList<>(rawSale.size());
        List<CalculatedLine> saleCalc = new ArrayList<>(rawSale.size());
        Set<UUID> usedSaleKeys = new LinkedHashSet<>();
        for (int i = 0; i < rawSale.size(); i++) {
            SaleLineInput line = rawSale.get(i);
            PreparedLine prepared = prepareLine("saleLines[" + i + "]", i + 1, false,
                    line.lineKey(), line.detailCategory(), line.linkedPurLineKey(),
                    line.productId(), line.hsCode(), line.isSample(), line.expectDeliveryDate(),
                    line.contractQty(), line.contractUnitId(), line.standardUnitId(), line.conversionRate(),
                    line.taxPrice(), line.vatRate(), line.brightCmsRate(), line.darkCmsRate(),
                    line.fobAmt(), line.cifAmt(), line.batchNo(), line.produceDate(), line.invalidDate(),
                    line.remark(), rates, refKeys, unitPairs, usedSaleKeys);
            saleLines.add(prepared);
            saleCalc.add(prepared.amounts());
        }

        if (!refKeys.isEmpty()) {
            references.requireAvailable(context, List.copyOf(refKeys));
        }
        if (!unitPairs.isEmpty()) {
            references.requireCompatibleUnits(context, unitPairs);
        }
        references.requireSelectableAccountingGroup(context, draft.accountingGroupId(), draft.departmentId());

        return new PreparedProjectRevision(
                projectNo, projectKind, draft.parentProjectId(), projectName, draft.projectDate(),
                projectMode, busiType, tradeType, elements,
                draft.companyId(), draft.departmentId(), draft.staffId(), draft.accountingGroupId(),
                draft.customerId(), draft.supplierId(), draft.trusterId(),
                draft.effectiveDate(), draft.expiryDate(), rates,
                TradeProjectAmountRules.sum(purCalc, rates),
                TradeProjectAmountRules.sum(saleCalc, rates),
                remark, changeReason, purLines, saleLines);
    }

    private PreparedLine prepareLine(
            String field, int sortOrder, boolean purchase,
            UUID lineKey, String rawCategory, UUID linkedKey,
            UUID productId, String hsCode, Boolean isSample, LocalDate expectDeliveryDate,
            BigDecimal contractQty, UUID contractUnitId, UUID standardUnitId, BigDecimal conversionRate,
            BigDecimal taxPrice, BigDecimal vatRate, BigDecimal brightCmsRate, BigDecimal darkCmsRate,
            BigDecimal fobAmt, BigDecimal cifAmt, String batchNo, LocalDate produceDate, LocalDate invalidDate,
            String remark, Rates rates, Set<Key> refKeys, List<ProductUnit> unitPairs, Set<UUID> usedKeys) {
        ProjectDetailCategory category = parseEnum(rawCategory, ProjectDetailCategory.class,
                field + ".detailCategory", "明细类别编码不合法");
        if (category == null || (purchase && !category.isPurchase()) || (!purchase && !category.isSale())) {
            throw invalid(field + ".detailCategory", purchase ? "采购明细类别须为 PUR110/PUR120/PUR121" : "销售明细类别须为 SALE110/SALE120");
        }
        if (productId == null) {
            throw invalid(field + ".productId", "商品必填");
        }
        if (contractUnitId == null) {
            throw invalid(field + ".contractUnitId", "交易计量单位必填");
        }
        UUID effStdUnit = standardUnitId == null ? contractUnitId : standardUnitId;
        BigDecimal effConv = conversionRate == null && effStdUnit.equals(contractUnitId)
                ? BigDecimal.ONE : conversionRate;
        String cleanHs = trimToNull(hsCode);
        if (cleanHs != null && cleanHs.length() > 32) {
            throw invalid(field + ".hsCode", "HS 编码不能超过 32 字符");
        }
        String cleanBatch = trimToNull(batchNo);
        if (cleanBatch != null && cleanBatch.length() > 64) {
            throw invalid(field + ".batchNo", "批次号不能超过 64 字符");
        }
        String cleanRemark = trimToNull(remark);
        if (cleanRemark != null && cleanRemark.length() > 500) {
            throw invalid(field + ".remark", "明细备注不能超过 500 字符");
        }
        UUID stableKey = lineKey == null ? UUID.randomUUID() : lineKey;
        if (!usedKeys.add(stableKey)) {
            throw invalid(field + ".lineKey", "明细稳定标识重复");
        }
        CalculatedLine amounts;
        try {
            amounts = TradeProjectAmountRules.calculateLine(
                    contractQty, effConv, taxPrice, vatRate,
                    brightCmsRate, darkCmsRate, fobAmt, cifAmt,
                    produceDate, invalidDate, rates);
        } catch (IllegalArgumentException ex) {
            throw invalid(field, ex.getMessage());
        }
        refKeys.add(new Key(PRODUCT, productId.toString()));
        refKeys.add(new Key(PRODUCT_UNIT, contractUnitId.toString()));
        unitPairs.add(new ProductUnit(productId, contractUnitId));
        if (!effStdUnit.equals(contractUnitId)) {
            refKeys.add(new Key(PRODUCT_UNIT, effStdUnit.toString()));
            unitPairs.add(new ProductUnit(productId, effStdUnit));
        }
        return new PreparedLine(
                stableKey, sortOrder, category, linkedKey, productId, cleanHs, Boolean.TRUE.equals(isSample),
                expectDeliveryDate, contractUnitId, effStdUnit, amounts, cleanBatch, produceDate, invalidDate,
                cleanRemark);
    }

    private static <E extends Enum<E>> E parseEnum(String raw, Class<E> type, String field, String message) {
        String value = trimToNull(raw);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            throw invalid(field, message);
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static ProjectRejection invalid(String field, String detail) {
        return new ProjectRejection(400, "PROJECT_INVALID", field, detail);
    }
}
