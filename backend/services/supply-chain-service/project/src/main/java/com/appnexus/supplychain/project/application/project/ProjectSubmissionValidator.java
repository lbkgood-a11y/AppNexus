package com.appnexus.supplychain.project.application.project;

import com.appnexus.supplychain.project.api.project.ProjectRejection;
import com.appnexus.supplychain.project.application.project.ProjectLifecycle.Submission;
import com.appnexus.supplychain.project.domain.project.ProjectDetailCategory;
import com.appnexus.supplychain.project.domain.project.ProjectElement;
import com.appnexus.supplychain.project.domain.project.TradeProject;
import com.appnexus.supplychain.project.domain.project.TradeProjectAmountRules;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 提交审批前修订完整性校验：核验日期、币种/汇率、变更原因，
 * 并按结构化 {@code businessElements} 校验采销规划明细非空（覆盖 PUR121）。
 */
public final class ProjectSubmissionValidator {
    /**
     * 校验锁定的提交快照。
     *
     * @param submission 提交快照
     * @param purpose 审批用途 CREATE 或 CHANGE
     */
    public void validate(Submission submission, TradeProject.Action purpose) {
        Map<String, Object> rev = submission.revision();
        if (blank(rev.get("projectName"))) {
            throw invalid("projectName", "提交审批前必须填写项目名称");
        }
        if (rev.get("effectiveDate") == null || rev.get("expiryDate") == null) {
            throw invalid("effectiveDate", "提交审批前必须填写生效日期和失效日期");
        }
        if (blank(rev.get("currency"))) {
            throw invalid("currency", "提交审批前必须填写项目币种");
        }
        if (rev.get("localRate") == null) {
            throw new ProjectRejection(400, "PROJECT_RATE_REQUIRED", "localRate", "提交审批前必须录入折本币汇率");
        }
        if (!blank(rev.get("report1Currency")) && rev.get("report1Rate") == null) {
            throw new ProjectRejection(400, "PROJECT_RATE_REQUIRED", "report1Rate", "已录入第一报告币时必须录入折算汇率");
        }
        if (!blank(rev.get("report2Currency")) && rev.get("report2Rate") == null) {
            throw new ProjectRejection(400, "PROJECT_RATE_REQUIRED", "report2Rate", "已录入第二报告币时必须录入折算汇率");
        }
        if (purpose == TradeProject.Action.CHANGE && blank(rev.get("changeReason"))) {
            throw invalid("changeReason", "提交变更审批前必须填写变更原因");
        }
        Set<ProjectElement> elements = ProjectElement.parse(text(rev.get("businessElements")));
        List<ProjectDetailCategory> purCategories = categories(submission.purLines());
        List<ProjectDetailCategory> saleCategories = categories(submission.saleLines());
        String missing = TradeProjectAmountRules.missingElementLines(elements, purCategories, saleCategories);
        if (missing != null) {
            throw new ProjectRejection(400, "PROJECT_LINES_REQUIRED", "businessElements", missing);
        }
    }

    private static List<ProjectDetailCategory> categories(List<Map<String, Object>> lines) {
        return lines.stream()
                .map(row -> ProjectDetailCategory.valueOf(String.valueOf(row.get("detailCategory"))))
                .toList();
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static boolean blank(Object value) {
        return value == null || value.toString().isBlank();
    }

    private static ProjectRejection invalid(String field, String detail) {
        return new ProjectRejection(400, "PROJECT_INVALID", field, detail);
    }
}
