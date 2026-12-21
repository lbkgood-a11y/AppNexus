package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.Filter;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 固定协议读取语句。租户条件独立绑定，平台将编译后的授权条件注入标记位置。 */
@Mapper
@PlatformScoped(tables = {"agr_agreement", "agr_agreement_revision", "agr_agreement_line", "agr_agreement_settlement", "agr_agreement_term", "agr_agreement_approval"})
public interface AgreementQueryMapper {
    String ROOT = " FROM agr_agreement a ";
    String GOVERNING = """
            JOIN agr_agreement_revision r ON r.tenant_id = a.tenant_id AND r.agreement_id = a.id
             AND r.id = COALESCE(a.current_revision_id, a.working_revision_id)
            """;
    String VERSIONS = """
            JOIN agr_agreement_revision r ON r.tenant_id = a.tenant_id AND r.agreement_id = a.id
            """;
    String TENANT = " WHERE a.tenant_id = UUID_TO_BIN(#{tenant}) ";
    String AGREEMENT = " AND a.id = UUID_TO_BIN(#{id}) ";
    String HEAD = """
            BIN_TO_UUID(a.id) id, a.agreement_no agreementNo, a.agreement_type agreementType,
            a.status, a.pending_action pendingAction, a.approval_state approvalState,
            a.revision_no revisionNo, a.version, a.approval_round approvalRound,
            a.approval_instance_id approvalInstanceId, a.termination_date terminationDate,
            a.termination_reason terminationReason, a.first_effective_at firstEffectiveAt,
            a.current_effective_at currentEffectiveAt, BIN_TO_UUID(a.company_id) companyId,
            BIN_TO_UUID(a.department_id) departmentId, BIN_TO_UUID(a.staff_id) staffId,
            BIN_TO_UUID(a.current_revision_id) currentRevisionId,
            BIN_TO_UUID(a.working_revision_id) workingRevisionId,
            BIN_TO_UUID(a.created_by) createdBy, a.created_at createdAt,
            BIN_TO_UUID(a.updated_by) updatedBy, a.updated_at updatedAt
            """;
    String SUMMARY = """
            , r.counter_agreement_no counterAgreementNo, BIN_TO_UUID(r.counterparty_id) counterpartyId,
            r.effective_date effectiveDate, r.expiry_date expiryDate, r.currency,
            r.purchase_amount purchaseAmount, r.sales_amount salesAmount
            """;
    String CRITERIA = """
            AND a.agreement_type = #{filter.agreementType}
            <if test="filter.status != null">AND a.status = #{filter.status}</if>
            <if test="filter.pendingAction != null">AND a.pending_action = #{filter.pendingAction}</if>
            <if test="filter.keyword != null and filter.keyword != ''">
              AND (LOCATE(#{filter.keyword}, a.agreement_no) > 0
                OR LOCATE(#{filter.keyword}, r.counter_agreement_no) > 0)
            </if>
            <if test="filter.counterpartyId != null">
              <bind name="counterpartyKey" value="filter.counterpartyId.toString()" />
              AND r.counterparty_id = UUID_TO_BIN(#{counterpartyKey})
            </if>
            <if test="filter.companyId != null">
              <bind name="companyKey" value="filter.companyId.toString()" />
              AND a.company_id = UUID_TO_BIN(#{companyKey})
            </if>
            <if test="filter.effectiveFrom != null">AND r.effective_date >= #{filter.effectiveFrom}</if>
            <if test="filter.effectiveTo != null">AND r.effective_date &lt;= #{filter.effectiveTo}</if>
            """;
    String REVISION = """
            BIN_TO_UUID(r.id) id, r.revision_no revisionNo, r.revision_kind revisionKind,
            r.revision_status revisionStatus, r.change_reason changeReason, r.effective_at effectiveAt,
            r.counter_agreement_no counterAgreementNo, r.agreement_nature agreementNature,
            r.trade_type tradeType, r.signing_type signingType, r.signing_date signingDate,
            r.signing_place signingPlace, r.bid_no bidNo, r.effective_date effectiveDate,
            r.expiry_date expiryDate, r.currency, r.local_currency localCurrency, r.local_rate localRate,
            r.report1_currency report1Currency, r.report2_currency report2Currency,
            r.report1_rate report1Rate, r.report2_rate report2Rate,
            r.commission_currency commissionCurrency, r.commission_basis commissionBasis,
            r.commission_rate commissionRate, BIN_TO_UUID(r.commission_party_id) commissionPartyId,
            r.remark, BIN_TO_UUID(r.company_id) companyId, BIN_TO_UUID(r.department_id) departmentId,
            BIN_TO_UUID(r.staff_id) staffId, BIN_TO_UUID(r.accounting_group_id) accountingGroupId,
            BIN_TO_UUID(r.counterparty_id) counterpartyId, BIN_TO_UUID(r.supplier_id) supplierId,
            BIN_TO_UUID(r.customer_id) customerId, r.purchase_amount purchaseAmount,
            r.purchase_local_amount purchaseLocalAmount, r.purchase_report1_amount purchaseReport1Amount,
            r.purchase_report2_amount purchaseReport2Amount, r.sales_amount salesAmount,
            r.sales_local_amount salesLocalAmount, r.sales_report1_amount salesReport1Amount,
            r.sales_report2_amount salesReport2Amount, BIN_TO_UUID(r.created_by) createdBy,
            r.created_at createdAt, BIN_TO_UUID(r.updated_by) updatedBy, r.updated_at updatedAt
            """;
    String REVISION_ID = " AND r.id = UUID_TO_BIN(#{revision}) ";

    /** @param tenant 可信租户 @param filter 分页、类型及其他条件 @param access 协议头权限谓词 @return 当前授权页 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"<script>", "SELECT ", HEAD, SUMMARY, ROOT, GOVERNING, TENANT, CRITERIA, " /*appnexus-bind:access*/ ",
            "ORDER BY <choose><when test=\"filter.sort == 'agreementNo'\">a.agreement_no ASC</when>",
            "<when test=\"filter.sort == 'effectiveDate'\">r.effective_date DESC</when>",
            "<otherwise>a.updated_at DESC</otherwise></choose>, a.id DESC LIMIT #{filter.pageSize} OFFSET #{offset}",
            "</script>"})
    List<Map<String, Object>> list(@Param("tenant") String tenant, @Param("filter") Filter filter,
            @Param("offset") long offset, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param filter 同一列表条件 @param access 同一权限谓词 @return 过滤后的总行数 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"<script> SELECT COUNT(*) ", ROOT, GOVERNING, TENANT, CRITERIA, " /*appnexus-bind:access*/ ", "</script>"})
    long count(@Param("tenant") String tenant, @Param("filter") Filter filter, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param access 协议头权限 @return 可见的唯一主记录 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT ", HEAD, SUMMARY, ROOT, GOVERNING, TENANT, AGREEMENT, " /*appnexus-bind:access*/ "})
    Map<String, Object> head(@Param("tenant") String tenant, @Param("id") String id, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param access 以修订归属编译的权限 @return 可见的版本历史 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT BIN_TO_UUID(r.id) id, r.revision_no revisionNo, r.revision_status revisionStatus,",
            "r.effective_at effectiveAt, r.change_reason changeReason ", ROOT, VERSIONS, TENANT, AGREEMENT, " /*appnexus-bind:access*/ ",
            " AND r.revision_no IS NOT NULL ORDER BY r.revision_no DESC"})
    List<Map<String, Object>> revisions(@Param("tenant") String tenant, @Param("id") String id,
            @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param no 稳定版本号 @param access 修订权限 @return 指定历史修订 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT ", REVISION, ROOT, VERSIONS, TENANT, AGREEMENT, " /*appnexus-bind:access*/ ", " AND r.revision_no = #{no}"})
    Map<String, Object> version(@Param("tenant") String tenant, @Param("id") String id, @Param("no") int no,
            @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 所属修订 UUID @param access 修订权限 @return 可见修订 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT ", REVISION, ROOT, VERSIONS, TENANT, AGREEMENT, REVISION_ID, " /*appnexus-bind:access*/ "})
    Map<String, Object> revision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 所属修订 UUID @param access 修订权限 @return 该版本真实商品行 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT BIN_TO_UUID(l.id) id, BIN_TO_UUID(l.line_key) lineKey, BIN_TO_UUID(l.product_id) productId,",
            "BIN_TO_UUID(l.unit_id) unitId, l.quantity, BIN_TO_UUID(l.customer_id) customerId,",
            "l.inherits_customer inheritsCustomer, l.purchase_unit_price purchaseUnitPrice, l.purchase_tax_rate purchaseTaxRate,",
            "l.sales_unit_price salesUnitPrice, l.sales_tax_rate salesTaxRate, l.remark ", ROOT, VERSIONS,
            "JOIN agr_agreement_line l ON l.tenant_id = r.tenant_id AND l.revision_id = r.id",
            TENANT, AGREEMENT, REVISION_ID, " /*appnexus-bind:access*/ ", "ORDER BY l.sort_order, l.id"})
    List<Map<String, Object>> lines(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 所属修订 UUID @param access 修订权限 @return 同一版本各侧结算 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT BIN_TO_UUID(s.id) id, s.side, s.timing, s.payment_method paymentMethod,",
            "s.due_date_basis dueDateBasis, s.term_days termDays, s.expected_date expectedDate,",
            "s.ratio, s.amount, s.local_amount localAmount, s.report1_amount report1Amount,",
            "s.report2_amount report2Amount, s.remark ", ROOT, VERSIONS,
            "JOIN agr_agreement_settlement s ON s.tenant_id = r.tenant_id AND s.revision_id = r.id",
            TENANT, AGREEMENT, REVISION_ID, " /*appnexus-bind:access*/ ", "ORDER BY s.sort_order, s.id"})
    List<Map<String, Object>> settlements(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 所属修订 UUID @param access 修订权限 @return 同一版本条款 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT BIN_TO_UUID(t.id) id, t.term_level termLevel, t.term_no termNo, t.title, t.content",
            ROOT, VERSIONS, "JOIN agr_agreement_term t ON t.tenant_id = r.tenant_id AND t.revision_id = r.id",
            TENANT, AGREEMENT, REVISION_ID, " /*appnexus-bind:access*/ ", "ORDER BY t.sort_order, t.id"})
    List<Map<String, Object>> terms(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param access 审批依据修订的权限 @return 有权访问的审批轮次 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "list")
    @Select({"SELECT BIN_TO_UUID(h.id) id, h.round_no roundNo, h.purpose, h.instance_id instanceId,",
            "h.result, h.submitted_at submittedAt, h.completed_at completedAt", ROOT,
            "JOIN agr_agreement_approval h ON h.tenant_id = a.tenant_id AND h.agreement_id = a.id",
            "JOIN agr_agreement_revision r ON r.tenant_id = a.tenant_id AND r.agreement_id = a.id",
            "AND r.id = COALESCE(h.revision_id, a.current_revision_id)",
            TENANT, AGREEMENT, " /*appnexus-bind:access*/ ", "ORDER BY h.round_no DESC"})
    List<Map<String, Object>> approvals(@Param("tenant") String tenant, @Param("id") String id,
            @Param("access") Predicate access);
}
