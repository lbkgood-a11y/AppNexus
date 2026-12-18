package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.agreement.application.agreement.PreparedRevision;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 协议草稿写语句。所有语句绑定同一协议标识的可信写入许可，
 * 子表始终按已锁定的工作修订定位，租户条件独立绑定。
 */
@Mapper
@PlatformScoped(tables = {"agr_agreement", "agr_agreement_revision", "agr_agreement_line", "agr_agreement_settlement", "agr_agreement_term"})
public interface AgreementDraftWriteMapper {
    String TENANT = " tenant_id = UUID_TO_BIN(#{tenant}) ";
    String AGREEMENT = " AND agreement_id = UUID_TO_BIN(#{id}) ";
    String REVISION = " AND id = UUID_TO_BIN(#{revision}) ";

    /** @param tenant 可信租户 @param id 协议 UUID @param access 保存计划谓词 @return 持锁的协议头 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "update")
    @Select({"SELECT ", AgreementQueryMapper.HEAD,
            AgreementQueryMapper.ROOT, AgreementQueryMapper.TENANT, AgreementQueryMapper.AGREEMENT,
            " /*appnexus-bind:access*/ ", "FOR UPDATE"})
    Map<String, Object> lock(@Param("tenant") String tenant, @Param("id") String id,
            @Param("access") Predicate access);

    /** @param tenant 可信租户 @param id 协议 UUID @param revision 工作修订 UUID @return 已锁定的工作修订原值 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "update")
    @Select("SELECT BIN_TO_UUID(r.id) id, r.revision_status revisionStatus, r.commission_rate commissionRate,"
            + " BIN_TO_UUID(r.commission_party_id) commissionPartyId, r.currency currency,"
            + " r.effective_date effectiveDate, r.expiry_date expiryDate, r.change_reason changeReason"
            + " FROM agr_agreement_revision r WHERE"
            + " r.tenant_id = UUID_TO_BIN(#{tenant}) AND r.agreement_id = UUID_TO_BIN(#{id})"
            + " AND r.id = UUID_TO_BIN(#{revision}) FOR UPDATE")
    Map<String, Object> lockRevision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision);

    /**
     * 读取已锁定工作修订现有明细的跨版本稳定标识，供未显式回传 lineKey 的草稿保存按同商品及有效客户延续原标识。
     *
     * @param tenant 可信租户 UUID
     * @param id 协议 UUID
     * @param revision 已锁定的工作修订 UUID
     * @return 现有明细的 lineKey、productId 及有效 customerId
     */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "update")
    @Select("SELECT BIN_TO_UUID(l.line_key) lineKey, BIN_TO_UUID(l.product_id) productId,"
            + " BIN_TO_UUID(l.customer_id) customerId FROM agr_agreement_line l"
            + " JOIN agr_agreement_revision r ON r.tenant_id = l.tenant_id AND r.id = l.revision_id"
            + " WHERE l.tenant_id = UUID_TO_BIN(#{tenant}) AND r.agreement_id = UUID_TO_BIN(#{id})"
            + " AND l.revision_id = UUID_TO_BIN(#{revision}) ORDER BY l.sort_order, l.id")
    java.util.List<Map<String, Object>> existingLineKeys(@Param("tenant") String tenant,
            @Param("id") String id, @Param("revision") String revision);

    /** 首次写入协议头；工作修订指针在修订落库后回填。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "create")
    @Insert("INSERT INTO agr_agreement(tenant_id,id,agreement_no,agreement_type,status,pending_action,approval_round,"
            + "revision_no,company_id,department_id,staff_id,version,created_by,updated_by)"
            + " VALUES(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{id}),#{r.agreementNo},#{r.type},'DRAFT','NONE',0,0,"
            + "UUID_TO_BIN(#{r.companyId}),UUID_TO_BIN(#{r.departmentId}),UUID_TO_BIN(#{r.staffId}),0,"
            + "UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
    int insertHead(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
            @Param("r") PreparedRevision revision);

    /** 新建时回填唯一工作修订指针。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "create")
    @Update("UPDATE agr_agreement SET working_revision_id = UUID_TO_BIN(#{revision}) WHERE" + TENANT
            + " AND id = UUID_TO_BIN(#{id})")
    int linkWorking(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    /** 按原版本保存治理归属与乐观锁；创建审计不覆盖。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "update")
    @Update("UPDATE agr_agreement SET company_id = UUID_TO_BIN(#{r.companyId}),"
            + " department_id = UUID_TO_BIN(#{r.departmentId}), staff_id = UUID_TO_BIN(#{r.staffId}),"
            + " version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + " AND id = UUID_TO_BIN(#{id}) AND version = #{version}")
    int updateHead(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version,
            @Param("actor") String actor, @Param("r") PreparedRevision revision);

    /** 写入首个工作修订。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "create")
    @Insert("INSERT INTO agr_agreement_revision(tenant_id,id,agreement_id,revision_kind,revision_status,"
            + "counter_agreement_no,agreement_nature,trade_type,signing_type,company_id,department_id,staff_id,"
            + "accounting_group_id,counterparty_id,supplier_id,customer_id,signing_date,signing_place,bid_no,"
            + "effective_date,expiry_date,currency,local_currency,local_rate,report1_currency,report2_currency,"
            + "report1_rate,report2_rate,commission_currency,commission_basis,commission_rate,commission_party_id,"
            + "remark,purchase_amount,purchase_local_amount,purchase_report1_amount,purchase_report2_amount,"
            + "sales_amount,sales_local_amount,sales_report1_amount,sales_report2_amount,created_by,updated_by)"
            + " VALUES(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{revision}),UUID_TO_BIN(#{id}),'CREATE','DRAFT',"
            + "#{r.counterAgreementNo},#{r.agreementNature},#{r.tradeType},#{r.signingType},"
            + "UUID_TO_BIN(#{r.companyId}),UUID_TO_BIN(#{r.departmentId}),UUID_TO_BIN(#{r.staffId}),"
            + "UUID_TO_BIN(#{r.accountingGroupId}),UUID_TO_BIN(#{r.counterpartyId}),UUID_TO_BIN(#{r.supplierId}),"
            + "UUID_TO_BIN(#{r.customerId}),#{r.signingDate},#{r.signingPlace},#{r.bidNo},#{r.effectiveDate},"
            + "#{r.expiryDate},#{r.currency},#{r.localCurrency},#{r.localRate},#{r.report1Currency},"
            + "#{r.report2Currency},#{r.report1Rate},#{r.report2Rate},#{r.commissionCurrency},"
            + "#{r.commissionBasis},#{r.commissionRate},UUID_TO_BIN(#{r.commissionPartyId}),#{r.remark},"
            + "#{r.purchase.amount},#{r.purchase.localAmount},#{r.purchase.report1Amount},"
            + "#{r.purchase.report2Amount},#{r.sales.amount},#{r.sales.localAmount},"
            + "#{r.sales.report1Amount},#{r.sales.report2Amount},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
    int insertRevision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("actor") String actor,
            @Param("r") PreparedRevision revisionContent);

    /** 只替换仍处于草稿状态的工作修订内容；协议号、类型与用途保持不变。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "update")
    @Update("UPDATE agr_agreement_revision SET counter_agreement_no=#{r.counterAgreementNo},"
            + " agreement_nature=#{r.agreementNature}, trade_type=#{r.tradeType}, signing_type=#{r.signingType},"
            + " company_id=UUID_TO_BIN(#{r.companyId}), department_id=UUID_TO_BIN(#{r.departmentId}),"
            + " staff_id=UUID_TO_BIN(#{r.staffId}), accounting_group_id=UUID_TO_BIN(#{r.accountingGroupId}),"
            + " counterparty_id=UUID_TO_BIN(#{r.counterpartyId}),"
            + " supplier_id=UUID_TO_BIN(#{r.supplierId}), customer_id=UUID_TO_BIN(#{r.customerId}),"
            + " signing_date=#{r.signingDate}, signing_place=#{r.signingPlace}, bid_no=#{r.bidNo},"
            + " effective_date=#{r.effectiveDate}, expiry_date=#{r.expiryDate}, currency=#{r.currency},"
            + " local_currency=#{r.localCurrency}, local_rate=#{r.localRate},"
            + " report1_currency=#{r.report1Currency}, report2_currency=#{r.report2Currency},"
            + " report1_rate=#{r.report1Rate}, report2_rate=#{r.report2Rate},"
            + " commission_currency=#{r.commissionCurrency}, commission_basis=#{r.commissionBasis},"
            + " commission_rate=#{r.commissionRate}, commission_party_id=UUID_TO_BIN(#{r.commissionPartyId}),"
            + " remark=#{r.remark}, change_reason=#{r.changeReason}, purchase_amount=#{r.purchase.amount},"
            + " purchase_local_amount=#{r.purchase.localAmount},"
            + " purchase_report1_amount=#{r.purchase.report1Amount},"
            + " purchase_report2_amount=#{r.purchase.report2Amount}, sales_amount=#{r.sales.amount},"
            + " sales_local_amount=#{r.sales.localAmount},"
            + " sales_report1_amount=#{r.sales.report1Amount},"
            + " sales_report2_amount=#{r.sales.report2Amount}, updated_by=UUID_TO_BIN(#{actor}),"
            + " updated_at=CURRENT_TIMESTAMP(6) WHERE" + TENANT + AGREEMENT + REVISION
            + " AND revision_status = 'DRAFT'")
    int updateRevision(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("actor") String actor,
            @Param("r") PreparedRevision revisionContent);

    /** 整体替换前移除已锁定工作修订的明细。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "update")
    @Delete("DELETE FROM agr_agreement_line WHERE" + TENANT
            + " AND revision_id = UUID_TO_BIN(#{revision})"
            + " AND revision_id IN (SELECT id FROM agr_agreement_revision WHERE" + TENANT + AGREEMENT + ")")
    int deleteLines(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    /** 整体替换前移除已锁定工作修订的结算记录。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "update")
    @Delete("DELETE FROM agr_agreement_settlement WHERE" + TENANT
            + " AND revision_id = UUID_TO_BIN(#{revision})"
            + " AND revision_id IN (SELECT id FROM agr_agreement_revision WHERE" + TENANT + AGREEMENT + ")")
    int deleteSettlements(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision);

    /** 整体替换前移除已锁定工作修订的条款。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "update")
    @Delete("DELETE FROM agr_agreement_term WHERE" + TENANT
            + " AND revision_id = UUID_TO_BIN(#{revision})"
            + " AND revision_id IN (SELECT id FROM agr_agreement_revision WHERE" + TENANT + AGREEMENT + ")")
    int deleteTerms(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    /** 写入单条商品明细及其两侧计算金额。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"create", "update"})
    @Insert("INSERT INTO agr_agreement_line(tenant_id,id,revision_id,line_key,sort_order,product_id,unit_id,quantity,"
            + "customer_id,inherits_customer,remark,purchase_unit_price,purchase_tax_rate,"
            + "purchase_amount_incl_tax,purchase_tax_amount,purchase_amount_excl_tax,purchase_unit_price_excl_tax,"
            + "purchase_local_amount,purchase_report1_amount,purchase_report2_amount,sales_unit_price,"
            + "sales_tax_rate,sales_amount_incl_tax,sales_tax_amount,sales_amount_excl_tax,"
            + "sales_unit_price_excl_tax,sales_local_amount,sales_report1_amount,sales_report2_amount,"
            + "created_by,updated_by) VALUES(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{lineId}),"
            + "UUID_TO_BIN(#{revision}),UUID_TO_BIN(#{l.lineKey}),#{sortOrder},UUID_TO_BIN(#{l.productId}),"
            + "UUID_TO_BIN(#{l.unitId}),#{l.quantity},UUID_TO_BIN(#{l.customerId}),#{l.inheritsCustomer},"
            + "#{l.remark},#{l.purchaseUnitPrice},#{l.purchaseTaxRate},#{l.purchase.gross},#{l.purchase.tax},"
            + "#{l.purchase.net},#{l.purchase.netUnitPrice},#{l.purchase.local},#{l.purchase.report1},"
            + "#{l.purchase.report2},#{l.salesUnitPrice},#{l.salesTaxRate},#{l.sales.gross},#{l.sales.tax},"
            + "#{l.sales.net},#{l.sales.netUnitPrice},#{l.sales.local},#{l.sales.report1},#{l.sales.report2},"
            + "UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
    int insertLine(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision,
            @Param("lineId") String lineId, @Param("sortOrder") int sortOrder, @Param("actor") String actor,
            @Param("l") PreparedRevision.Line line);

    /** 写入单条结算记录及其分摊金额。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"create", "update"})
    @Insert("INSERT INTO agr_agreement_settlement(tenant_id,id,revision_id,sort_order,side,timing,payment_method,"
            + "due_date_basis,term_days,expected_date,ratio,amount,local_amount,report1_amount,report2_amount,"
            + "remark,created_by,updated_by) VALUES(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{settlementId}),"
            + "UUID_TO_BIN(#{revision}),#{sortOrder},#{s.side},#{s.timing},#{s.paymentMethod},"
            + "#{s.dueDateBasis},#{s.termDays},#{s.expectedDate},#{s.ratio},#{s.amount},#{s.localAmount},"
            + "#{s.report1Amount},#{s.report2Amount},#{s.remark},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
    int insertSettlement(@Param("tenant") String tenant, @Param("id") String id,
            @Param("revision") String revision, @Param("settlementId") String settlementId,
            @Param("sortOrder") int sortOrder, @Param("actor") String actor,
            @Param("s") PreparedRevision.Settlement settlement);

    /** 写入单条手工条款。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = {"create", "update"})
    @Insert("INSERT INTO agr_agreement_term(tenant_id,id,revision_id,sort_order,term_level,term_no,title,content,"
            + "created_by,updated_by) VALUES(UUID_TO_BIN(#{tenant}),UUID_TO_BIN(#{termId}),"
            + "UUID_TO_BIN(#{revision}),#{sortOrder},#{t.termLevel},#{t.termNo},#{t.title},#{t.content},"
            + "UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))")
    int insertTerm(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision,
            @Param("termId") String termId, @Param("sortOrder") int sortOrder, @Param("actor") String actor,
            @Param("t") PreparedRevision.Term term);

    /** 新建后按本次计划复核目标归属；不在范围内时整笔回滚。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "create")
    @Select({"SELECT a.id FROM agr_agreement a", AgreementQueryMapper.TENANT, AgreementQueryMapper.AGREEMENT,
            " /*appnexus-bind:access*/ "})
    Map<String, Object> verifyScope(@Param("tenant") String tenant, @Param("id") String id,
            @Param("access") Predicate access);
}
