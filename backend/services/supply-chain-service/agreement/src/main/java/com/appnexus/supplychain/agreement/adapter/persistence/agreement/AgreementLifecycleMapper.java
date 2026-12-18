package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import java.time.LocalDate;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 协议生命周期固定语句：提交、变更、放弃变更和终止。
 * 所有语句绑定同一协议标识的可信写入许可，子表始终按已锁定的工作修订定位，租户条件独立绑定。
 */
@Mapper
@PlatformScoped(tables = {"agr_agreement", "agr_agreement_revision", "agr_agreement_line", "agr_agreement_settlement", "agr_agreement_term", "agr_agreement_approval"})
public interface AgreementLifecycleMapper {
    String TENANT = " tenant_id = UUID_TO_BIN(#{tenant}) ";
    String AGREEMENT = " AND id = UUID_TO_BIN(#{id}) ";
    String REVISION = " AND agreement_id = UUID_TO_BIN(#{id}) AND id = UUID_TO_BIN(#{revision}) ";
    String SOURCE = " AND agreement_id = UUID_TO_BIN(#{id}) AND id = UUID_TO_BIN(#{source}) ";
    /** 变更复制保留的内容列；标识、状态、版本号、时间和审计列由语句重新生成。 */
    String REVISION_CONTENT = """
            counter_agreement_no, agreement_nature, trade_type, signing_type, company_id, department_id, staff_id,
            accounting_group_id, counterparty_id, supplier_id, customer_id, signing_date, signing_place, bid_no,
            effective_date, expiry_date, currency, local_currency, local_rate, rate_source, report1_currency,
            report2_currency, report1_rate, report2_rate, commission_currency, commission_basis, commission_rate,
            commission_party_id, remark, purchase_amount, purchase_local_amount, purchase_report1_amount,
            purchase_report2_amount, sales_amount, sales_local_amount, sales_report1_amount, sales_report2_amount
            """;
    String LINE_CONTENT = """
            line_key, sort_order, product_id, unit_id, quantity, customer_id, inherits_customer, remark,
            purchase_unit_price, purchase_tax_rate, purchase_amount_incl_tax, purchase_tax_amount,
            purchase_amount_excl_tax, purchase_unit_price_excl_tax, purchase_local_amount, purchase_report1_amount,
            purchase_report2_amount, sales_unit_price, sales_tax_rate, sales_amount_incl_tax, sales_tax_amount,
            sales_amount_excl_tax, sales_unit_price_excl_tax, sales_local_amount, sales_report1_amount,
            sales_report2_amount
            """;
    String SETTLEMENT_CONTENT = """
            sort_order, side, timing, payment_method, due_date_basis, term_days, expected_date, ratio, amount,
            local_amount, report1_amount, report2_amount, remark
            """;
    String TERM_CONTENT = " sort_order, term_level, term_no, title, content, template_id, template_line_id ";

    /**
     * @param tenant 可信租户 @param id 协议 UUID @param access 本次计划谓词 @return 持锁的协议头及数据库当前 UTC 时间
     */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Select({"SELECT ", AgreementQueryMapper.HEAD, ", UTC_TIMESTAMP(6) databaseNow",
            AgreementQueryMapper.ROOT, AgreementQueryMapper.TENANT, AgreementQueryMapper.AGREEMENT,
            " /*appnexus-bind:access*/ ", "FOR UPDATE"})
    Map<String, Object> lock(@Param("tenant") String tenant, @Param("id") String id,
            @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 修订 UUID @return 持锁的修订头字段 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Select("SELECT BIN_TO_UUID(r.id) id, r.revision_status revisionStatus, r.change_reason changeReason,"
            + " BIN_TO_UUID(r.company_id) companyId, BIN_TO_UUID(r.department_id) departmentId,"
            + " BIN_TO_UUID(r.staff_id) staffId, BIN_TO_UUID(r.accounting_group_id) accountingGroupId,"
            + " BIN_TO_UUID(r.counterparty_id) counterpartyId,"
            + " BIN_TO_UUID(r.supplier_id) supplierId, BIN_TO_UUID(r.customer_id) customerId,"
            + " BIN_TO_UUID(r.commission_party_id) commissionPartyId, r.agreement_nature agreementNature,"
            + " r.trade_type tradeType, r.signing_type signingType, r.commission_basis commissionBasis,"
            + " r.effective_date effectiveDate, r.expiry_date expiryDate, r.currency, r.local_currency localCurrency,"
            + " r.local_rate localRate, r.report1_currency report1Currency, r.report2_currency report2Currency,"
            + " r.report1_rate report1Rate, r.report2_rate report2Rate FROM agr_agreement_revision r WHERE"
            + " r.tenant_id = UUID_TO_BIN(#{tenant}) AND r.agreement_id = UUID_TO_BIN(#{id})"
            + " AND r.id = UUID_TO_BIN(#{revision}) FOR UPDATE")
    Map<String, Object> lockRevision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 修订 UUID @return 该修订的商品明细，按稳定顺序排列 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Select("SELECT BIN_TO_UUID(l.product_id) productId, BIN_TO_UUID(l.unit_id) unitId, l.quantity,"
            + " BIN_TO_UUID(l.customer_id) customerId, l.inherits_customer inheritsCustomer,"
            + " l.purchase_unit_price purchaseUnitPrice, l.purchase_tax_rate purchaseTaxRate,"
            + " l.sales_unit_price salesUnitPrice, l.sales_tax_rate salesTaxRate FROM agr_agreement_line l"
            + " JOIN agr_agreement_revision r ON r.tenant_id = l.tenant_id AND r.id = l.revision_id"
            + " WHERE l.tenant_id = UUID_TO_BIN(#{tenant}) AND r.agreement_id = UUID_TO_BIN(#{id})"
            + " AND l.revision_id = UUID_TO_BIN(#{revision}) ORDER BY l.sort_order, l.id")
    java.util.List<Map<String, Object>> lines(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 修订 UUID @return 该修订的结算记录，按稳定顺序排列 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Select("SELECT s.side, s.timing, s.payment_method paymentMethod, s.due_date_basis dueDateBasis,"
            + " s.term_days termDays, s.expected_date expectedDate, s.ratio FROM agr_agreement_settlement s"
            + " JOIN agr_agreement_revision r ON r.tenant_id = s.tenant_id AND r.id = s.revision_id"
            + " WHERE s.tenant_id = UUID_TO_BIN(#{tenant}) AND r.agreement_id = UUID_TO_BIN(#{id})"
            + " AND s.revision_id = UUID_TO_BIN(#{revision}) ORDER BY s.sort_order, s.id")
    java.util.List<Map<String, Object>> settlements(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision);

    /**
     * 冻结协议头并开启新审批轮次。条件包含原版本，状态迁移和版本推进必须一次完成。
     * @param tenant 可信租户 @param id 协议 UUID @param version 客户端读取的乐观锁版本 @param actor 可信账号
     * @param purpose 审批用途 @param round 新轮次号 @param terminationDate 申请终止日期，其余用途为空
     * @param terminationReason 申请终止原因，其余用途为空
     * @return 影响行数
     */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Update("UPDATE agr_agreement SET pending_action = #{purpose}, approval_state = 'SUBMITTED',"
            + " approval_round = #{round}, approval_applicant_id = UUID_TO_BIN(#{actor}),"
            + " approval_instance_id = NULL, approval_delivery_id = NULL,"
            + " termination_date = #{terminationDate}, termination_reason = #{terminationReason},"
            + " version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + AGREEMENT + " AND version = #{version}")
    int freeze(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version,
            @Param("actor") String actor, @Param("purpose") String purpose, @Param("round") int round,
            @Param("terminationDate") LocalDate terminationDate,
            @Param("terminationReason") String terminationReason);

    /** 冻结工作修订；只允许仍处于草稿状态的修订进入审批。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Update("UPDATE agr_agreement_revision SET revision_status = 'SUBMITTED', submitted_at = CURRENT_TIMESTAMP(6),"
            + " updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + REVISION + " AND revision_status = 'DRAFT'")
    int submitRevision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("actor") String actor);

    /** 登记本轮审批；实例标识在启动流程后于同一事务绑定。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Insert("INSERT INTO agr_agreement_approval(tenant_id, id, agreement_id, round_no, purpose, revision_id,"
            + " basis_version, applicant_id, created_by, updated_by)"
            + " VALUES(UUID_TO_BIN(#{tenant}), UUID_TO_BIN(#{approval}), UUID_TO_BIN(#{id}), #{round},"
            + " #{purpose}, UUID_TO_BIN(#{revision}), #{basisVersion}, UUID_TO_BIN(#{actor}),"
            + " UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))")
    int insertApproval(@Param("tenant") String tenant, @Param("approval") String approval,
            @Param("id") String id, @Param("round") int round, @Param("purpose") String purpose,
            @Param("revision") String revision, @Param("basisVersion") long basisVersion,
            @Param("actor") String actor);

    /** 绑定本轮流程实例；只允许申请人刚冻结且尚未绑定实例的轮次。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Update("UPDATE agr_agreement SET approval_instance_id = #{instance} WHERE" + TENANT + AGREEMENT
            + " AND approval_state = 'SUBMITTED' AND approval_instance_id IS NULL"
            + " AND approval_applicant_id = UUID_TO_BIN(#{actor}) AND approval_round = #{round}")
    int bindHead(@Param("tenant") String tenant, @Param("id") String id, @Param("instance") String instance,
            @Param("actor") String actor, @Param("round") int round);

    /** 绑定审批轮次的流程实例；实例唯一约束保证不会绑定到其他轮次。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"submit", "change", "terminate"})
    @Update("UPDATE agr_agreement_approval SET instance_id = #{instance}, updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + " AND agreement_id = UUID_TO_BIN(#{id}) AND round_no = #{round}"
            + " AND instance_id IS NULL")
    int bindApproval(@Param("tenant") String tenant, @Param("id") String id,
            @Param("instance") String instance, @Param("round") int round);

    /** 以当前生效修订为来源复制变更草稿；来源必须仍是生效状态。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "change")
    @Insert("INSERT INTO agr_agreement_revision(tenant_id, id, agreement_id, revision_kind, revision_status,"
            + " base_revision_id, " + REVISION_CONTENT + ", created_by, updated_by)"
            + " SELECT tenant_id, UUID_TO_BIN(#{revision}), agreement_id, 'CHANGE', 'DRAFT', id, "
            + REVISION_CONTENT + ", UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}) FROM agr_agreement_revision"
            + " WHERE" + TENANT + SOURCE + " AND revision_status = 'EFFECTIVE'")
    int copyRevision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("source") String source,
            @Param("actor") String actor);

    /** 复制明细并保留跨修订稳定的明细标识。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "change")
    @Insert("INSERT INTO agr_agreement_line(tenant_id, id, revision_id, " + LINE_CONTENT + ", created_by, updated_by)"
            + " SELECT tenant_id, UUID_TO_BIN(UUID()), UUID_TO_BIN(#{revision}), " + LINE_CONTENT
            + ", UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}) FROM agr_agreement_line"
            + " WHERE" + TENANT + " AND revision_id = UUID_TO_BIN(#{source})")
    int copyLines(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("source") String source,
            @Param("actor") String actor);

    /** 复制结算记录。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "change")
    @Insert("INSERT INTO agr_agreement_settlement(tenant_id, id, revision_id, " + SETTLEMENT_CONTENT
            + ", created_by, updated_by) SELECT tenant_id, UUID_TO_BIN(UUID()), UUID_TO_BIN(#{revision}), "
            + SETTLEMENT_CONTENT + ", UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}) FROM agr_agreement_settlement"
            + " WHERE" + TENANT + " AND revision_id = UUID_TO_BIN(#{source})")
    int copySettlements(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("source") String source,
            @Param("actor") String actor);

    /** 复制手工条款。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "change")
    @Insert("INSERT INTO agr_agreement_term(tenant_id, id, revision_id, " + TERM_CONTENT
            + ", created_by, updated_by) SELECT tenant_id, UUID_TO_BIN(UUID()), UUID_TO_BIN(#{revision}), "
            + TERM_CONTENT + ", UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}) FROM agr_agreement_term"
            + " WHERE" + TENANT + " AND revision_id = UUID_TO_BIN(#{source})")
    int copyTerms(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("source") String source,
            @Param("actor") String actor);

    /** 发起变更：切换工作修订指针并清空上一轮审批状态与实例回执；生效修订指针不变。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "change")
    @Update("UPDATE agr_agreement SET working_revision_id = UUID_TO_BIN(#{revision}), pending_action = 'CHANGE',"
            + " approval_state = NULL, approval_instance_id = NULL, approval_delivery_id = NULL,"
            + " approval_applicant_id = NULL, version = version + 1, updated_by = UUID_TO_BIN(#{actor}),"
            + " updated_at = CURRENT_TIMESTAMP(6) WHERE" + TENANT + AGREEMENT + " AND version = #{version}")
    int startChange(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version,
            @Param("revision") String revision, @Param("actor") String actor);

    /** 放弃变更：工作修订保留为已放弃状态，供历史追溯。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "change")
    @Update("UPDATE agr_agreement_revision SET revision_status = 'DISCARDED', discard_reason = 'USER',"
            + " updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + REVISION + " AND revision_status = 'DRAFT'")
    int discardRevision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("actor") String actor);

    /** 放弃变更：清除工作修订指针，保留审批状态和生效修订。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "change")
    @Update("UPDATE agr_agreement SET working_revision_id = NULL, pending_action = 'NONE',"
            + " version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + AGREEMENT + " AND version = #{version}")
    int discardChange(@Param("tenant") String tenant, @Param("id") String id,
            @Param("version") long version, @Param("actor") String actor);
}
