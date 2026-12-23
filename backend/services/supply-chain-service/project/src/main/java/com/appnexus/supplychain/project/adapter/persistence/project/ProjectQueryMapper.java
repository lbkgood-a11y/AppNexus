package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Filter;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 业务项目受控读取 SQL 映射。租户条件独立绑定，平台在 {@code appnexus-bind:access} 处注入编译后的行范围谓词。
 */
@Mapper
@PlatformScoped(tables = {
    "prj_project", "prj_project_revision", "prj_project_pur_line", "prj_project_sale_line", "prj_project_approval"
})
public interface ProjectQueryMapper {
    String ROOT = " FROM prj_project p ";
    String GOVERNING = """
            JOIN prj_project_revision r ON r.tenant_id = p.tenant_id AND r.project_id = p.id
             AND r.id = COALESCE(p.current_revision_id, p.working_revision_id)
            """;
    String TENANT = " WHERE p.tenant_id = UUID_TO_BIN(#{tenant}) ";
    String PROJECT = " AND p.id = UUID_TO_BIN(#{id}) ";
    String HEAD = """
            BIN_TO_UUID(p.id) id, p.project_no projectNo, p.project_kind projectKind,
            p.trade_type tradeType, p.status, p.pending_action pendingAction,
            p.approval_state approvalState, p.approval_round approvalRound,
            p.approval_instance_id approvalInstanceId, p.revision_no revisionNo,
            p.version, p.first_effective_at firstEffectiveAt,
            p.current_effective_at currentEffectiveAt, p.completed_at completedAt,
            p.termination_date terminationDate, p.termination_reason terminationReason,
            BIN_TO_UUID(p.company_id) companyId, BIN_TO_UUID(p.department_id) departmentId,
            BIN_TO_UUID(p.staff_id) staffId, BIN_TO_UUID(p.current_revision_id) currentRevisionId,
            BIN_TO_UUID(p.working_revision_id) workingRevisionId,
            BIN_TO_UUID(p.created_by) createdBy, p.created_at createdAt,
            BIN_TO_UUID(p.updated_by) updatedBy, p.updated_at updatedAt
            """;
    String SUMMARY = """
            , r.project_name projectName, r.project_mode projectMode, r.project_date projectDate,
            r.effective_date effectiveDate, r.expiry_date expiryDate, r.currency,
            r.purchase_amount purchaseAmount, r.sales_amount salesAmount,
            BIN_TO_UUID(r.parent_project_id) parentProjectId,
            BIN_TO_UUID(r.customer_id) customerId, BIN_TO_UUID(r.supplier_id) supplierId
            """;
    String CRITERIA = """
            <if test="filter.projectKind != null and filter.projectKind != ''">AND p.project_kind = #{filter.projectKind}</if>
            <if test="filter.status != null and filter.status != ''">AND p.status = #{filter.status}</if>
            <if test="filter.pendingAction != null and filter.pendingAction != ''">AND p.pending_action = #{filter.pendingAction}</if>
            <if test="filter.tradeType != null and filter.tradeType != ''">AND p.trade_type = #{filter.tradeType}</if>
            <if test="filter.companyId != null">
              <bind name="companyKey" value="filter.companyId.toString()" />
              AND p.company_id = UUID_TO_BIN(#{companyKey})
            </if>
            <if test="filter.keyword != null and filter.keyword != ''">
              AND (LOCATE(#{filter.keyword}, p.project_no) > 0
                OR LOCATE(#{filter.keyword}, r.project_name) > 0)
            </if>
            <if test="filter.effectiveFrom != null">AND r.effective_date >= #{filter.effectiveFrom}</if>
            <if test="filter.effectiveTo != null">AND r.effective_date &lt;= #{filter.effectiveTo}</if>
            """;
    String REVISION = """
            BIN_TO_UUID(r.id) id, r.revision_kind revisionKind, r.revision_status revisionStatus,
            r.revision_no revisionNo, BIN_TO_UUID(r.base_revision_id) baseRevisionId,
            r.change_reason changeReason, r.discard_reason discardReason,
            BIN_TO_UUID(r.parent_project_id) parentProjectId, r.project_name projectName,
            r.project_date projectDate, r.project_mode projectMode, r.busi_type busiType,
            r.trade_type tradeType, r.business_elements businessElements,
            BIN_TO_UUID(r.company_id) companyId, BIN_TO_UUID(r.department_id) departmentId,
            BIN_TO_UUID(r.staff_id) staffId, BIN_TO_UUID(r.accounting_group_id) accountingGroupId,
            BIN_TO_UUID(r.customer_id) customerId, BIN_TO_UUID(r.supplier_id) supplierId,
            BIN_TO_UUID(r.truster_id) trusterId, r.effective_date effectiveDate,
            r.expiry_date expiryDate, r.currency, r.local_currency localCurrency, r.local_rate localRate,
            r.rate_source rateSource, r.report1_currency report1Currency, r.report1_rate report1Rate,
            r.report2_currency report2Currency, r.report2_rate report2Rate,
            r.purchase_amount purchaseAmount, r.purchase_local_amount purchaseLocalAmount,
            r.purchase_report1_amount purchaseReport1Amount, r.purchase_report2_amount purchaseReport2Amount,
            r.sales_amount salesAmount, r.sales_local_amount salesLocalAmount,
            r.sales_report1_amount salesReport1Amount, r.sales_report2_amount salesReport2Amount,
            r.remark, r.submitted_at submittedAt, r.approved_at approvedAt, r.effective_at effectiveAt,
            BIN_TO_UUID(r.created_by) createdBy, r.created_at createdAt,
            BIN_TO_UUID(r.updated_by) updatedBy, r.updated_at updatedAt
            """;
    String LINE_COMMON = """
            BIN_TO_UUID(l.id) id, BIN_TO_UUID(l.line_key) lineKey, l.sort_order sortOrder,
            l.detail_category detailCategory, BIN_TO_UUID(l.product_id) productId,
            l.hs_code hsCode, l.is_sample isSample, l.expect_delivery_date expectDeliveryDate,
            l.contract_qty contractQty, BIN_TO_UUID(l.contract_unit_id) contractUnitId,
            l.standard_qty standardQty, BIN_TO_UUID(l.standard_unit_id) standardUnitId,
            l.conversion_rate conversionRate, l.tax_price taxPrice, l.tax_amt taxAmt,
            l.vat_rate vatRate, l.vat_amt vatAmt, l.net_price netPrice, l.net_amt netAmt,
            l.std_amt stdAmt, l.report1_amt report1Amt, l.report2_amt report2Amt,
            l.bright_cms_rate brightCmsRate, l.bright_cms_price brightCmsPrice,
            l.bright_cms_amt brightCmsAmt, l.bright_cms_local_amt brightCmsLocalAmt,
            l.bright_cms_report1_amt brightCmsReport1Amt, l.bright_cms_report2_amt brightCmsReport2Amt,
            l.dark_cms_rate darkCmsRate, l.dark_cms_price darkCmsPrice,
            l.dark_cms_amt darkCmsAmt, l.dark_cms_local_amt darkCmsLocalAmt,
            l.dark_cms_report1_amt darkCmsReport1Amt, l.dark_cms_report2_amt darkCmsReport2Amt,
            l.fob_amt fobAmt, l.fob_local_amt fobLocalAmt,
            l.fob_report1_amt fobReport1Amt, l.fob_report2_amt fobReport2Amt,
            l.cif_amt cifAmt, l.cif_local_amt cifLocalAmt,
            l.cif_report1_amt cifReport1Amt, l.cif_report2_amt cifReport2Amt,
            l.batch_no batchNo, l.produce_date produceDate, l.invalid_date invalidDate, l.remark,
            BIN_TO_UUID(l.created_by) createdBy, l.created_at createdAt,
            BIN_TO_UUID(l.updated_by) updatedBy, l.updated_at updatedAt
            """;

    /** 分页总数查询。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select({"<script>", "SELECT COUNT(1)", ROOT, GOVERNING, TENANT, CRITERIA,
            " /*appnexus-bind:access*/ ", "</script>"})
    long count(@Param("tenant") String tenant, @Param("filter") Filter filter, @Param("access") Predicate access);

    /** 分页列表查询。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select({"<script>", "SELECT ", HEAD, SUMMARY, ROOT, GOVERNING, TENANT, CRITERIA,
            " /*appnexus-bind:access*/ ",
            "ORDER BY <choose><when test=\"filter.sort == 'projectNo'\">p.project_no ASC</when>",
            "<otherwise>p.updated_at DESC, p.id DESC</otherwise></choose> ",
            "LIMIT #{filter.pageSize} OFFSET #{offset}", "</script>"})
    List<Map<String, Object>> list(@Param("tenant") String tenant, @Param("filter") Filter filter,
                                   @Param("offset") long offset, @Param("access") Predicate access);

    /** 读取单条项目头（含行范围校验）。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select("SELECT " + HEAD + ROOT + TENANT + PROJECT + " /*appnexus-bind:access*/ ")
    Map<String, Object> head(@Param("tenant") String tenant, @Param("id") String id,
                             @Param("access") Predicate access);

    /** 读取指定修订头。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select("SELECT " + REVISION + " FROM prj_project_revision r"
            + " JOIN prj_project p ON p.tenant_id = r.tenant_id AND p.id = r.project_id"
            + " WHERE r.tenant_id = UUID_TO_BIN(#{tenant}) AND r.project_id = UUID_TO_BIN(#{id})"
            + " AND r.id = UUID_TO_BIN(#{revision}) /*appnexus-bind:access*/ ")
    Map<String, Object> revisionById(@Param("tenant") String tenant, @Param("id") String id,
                                     @Param("revision") String revision, @Param("access") Predicate access);

    /** 按生效版本号读取修订头。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select("SELECT " + REVISION + " FROM prj_project_revision r"
            + " JOIN prj_project p ON p.tenant_id = r.tenant_id AND p.id = r.project_id"
            + " WHERE r.tenant_id = UUID_TO_BIN(#{tenant}) AND r.project_id = UUID_TO_BIN(#{id})"
            + " AND r.revision_no = #{revisionNo} /*appnexus-bind:access*/ ")
    Map<String, Object> version(@Param("tenant") String tenant, @Param("id") String id,
                                @Param("revisionNo") int revisionNo, @Param("access") Predicate access);

    /** 读取历史修订摘要列表（仅已生效或已封存）。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select("SELECT BIN_TO_UUID(r.id) id, r.revision_no revisionNo, r.revision_kind revisionKind,"
            + " r.revision_status revisionStatus, r.change_reason changeReason, r.effective_at effectiveAt,"
            + " r.purchase_amount purchaseAmount, r.sales_amount salesAmount, r.currency"
            + " FROM prj_project_revision r"
            + " JOIN prj_project p ON p.tenant_id = r.tenant_id AND p.id = r.project_id"
            + " WHERE r.tenant_id = UUID_TO_BIN(#{tenant}) AND r.project_id = UUID_TO_BIN(#{id})"
            + " AND r.revision_status IN ('EFFECTIVE', 'SUPERSEDED') /*appnexus-bind:access*/ "
            + " ORDER BY r.revision_no DESC")
    List<Map<String, Object>> revisions(@Param("tenant") String tenant, @Param("id") String id,
                                        @Param("access") Predicate access);

    /** 读取指定修订的采购规划明细。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select("SELECT " + LINE_COMMON + ", BIN_TO_UUID(l.linked_sale_line_key) linkedSaleLineKey"
            + " FROM prj_project_pur_line l"
            + " JOIN prj_project_revision r ON r.tenant_id = l.tenant_id AND r.id = l.revision_id"
            + " JOIN prj_project p ON p.tenant_id = r.tenant_id AND p.id = r.project_id"
            + " WHERE l.tenant_id = UUID_TO_BIN(#{tenant}) AND r.project_id = UUID_TO_BIN(#{id})"
            + " AND l.revision_id = UUID_TO_BIN(#{revision}) /*appnexus-bind:access*/ "
            + " ORDER BY l.sort_order ASC, l.id ASC")
    List<Map<String, Object>> purLines(@Param("tenant") String tenant, @Param("id") String id,
                                       @Param("revision") String revision, @Param("access") Predicate access);

    /** 读取指定修订的销售规划明细。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select("SELECT " + LINE_COMMON + ", BIN_TO_UUID(l.linked_pur_line_key) linkedPurLineKey"
            + " FROM prj_project_sale_line l"
            + " JOIN prj_project_revision r ON r.tenant_id = l.tenant_id AND r.id = l.revision_id"
            + " JOIN prj_project p ON p.tenant_id = r.tenant_id AND p.id = r.project_id"
            + " WHERE l.tenant_id = UUID_TO_BIN(#{tenant}) AND r.project_id = UUID_TO_BIN(#{id})"
            + " AND l.revision_id = UUID_TO_BIN(#{revision}) /*appnexus-bind:access*/ "
            + " ORDER BY l.sort_order ASC, l.id ASC")
    List<Map<String, Object>> saleLines(@Param("tenant") String tenant, @Param("id") String id,
                                        @Param("revision") String revision, @Param("access") Predicate access);

    /** 读取项目审批轮次历史。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "list")
    @Select("SELECT BIN_TO_UUID(a.id) id, a.round_no roundNo, a.purpose, BIN_TO_UUID(a.revision_id) revisionId,"
            + " a.basis_version basisVersion, a.instance_id instanceId, BIN_TO_UUID(a.applicant_id) applicantId,"
            + " a.result, a.submitted_at submittedAt, a.completed_at completedAt"
            + " FROM prj_project_approval a"
            + " JOIN prj_project p ON p.tenant_id = a.tenant_id AND p.id = a.project_id"
            + " WHERE a.tenant_id = UUID_TO_BIN(#{tenant}) AND a.project_id = UUID_TO_BIN(#{id})"
            + " /*appnexus-bind:access*/ "
            + " ORDER BY a.round_no DESC")
    List<Map<String, Object>> approvals(@Param("tenant") String tenant, @Param("id") String id,
                                        @Param("access") Predicate access);
}
