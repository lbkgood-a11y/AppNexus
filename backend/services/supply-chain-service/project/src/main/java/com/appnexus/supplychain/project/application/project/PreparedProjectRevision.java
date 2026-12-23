package com.appnexus.supplychain.project.application.project;

import com.appnexus.supplychain.project.domain.project.ProjectDetailCategory;
import com.appnexus.supplychain.project.domain.project.ProjectElement;
import com.appnexus.supplychain.project.domain.project.ProjectKind;
import com.appnexus.supplychain.project.domain.project.ProjectMode;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules.CalculatedLine;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules.Rates;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules.SideTotals;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 经服务端校验与重算后待持久化的业务项目工作修订快照。
 */
public record PreparedProjectRevision(
        String projectNo,
        ProjectKind projectKind,
        UUID parentProjectId,
        String projectName,
        LocalDate projectDate,
        ProjectMode projectMode,
        String busiType,
        String tradeType,
        Set<ProjectElement> businessElements,
        UUID companyId,
        UUID departmentId,
        UUID staffId,
        UUID accountingGroupId,
        UUID customerId,
        UUID supplierId,
        UUID trusterId,
        LocalDate effectiveDate,
        LocalDate expiryDate,
        Rates rates,
        SideTotals purchaseTotals,
        SideTotals salesTotals,
        String remark,
        String changeReason,
        List<PreparedLine> purLines,
        List<PreparedLine> saleLines) {

    /** 单条经校验和服务端计算的采购/销售规划明细。 */
    public record PreparedLine(
            UUID lineKey,
            int sortOrder,
            ProjectDetailCategory detailCategory,
            UUID linkedLineKey,
            UUID productId,
            String hsCode,
            boolean isSample,
            LocalDate expectDeliveryDate,
            UUID contractUnitId,
            UUID standardUnitId,
            CalculatedLine amounts,
            String batchNo,
            LocalDate produceDate,
            LocalDate invalidDate,
            String remark) {
    }
}
