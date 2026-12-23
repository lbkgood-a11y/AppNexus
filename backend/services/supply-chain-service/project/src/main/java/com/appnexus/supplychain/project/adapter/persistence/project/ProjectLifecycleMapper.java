package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 业务项目生命周期 SQL 映射：提交冻结、发起/放弃变更、终止申请、完结与重开。
 */
@Mapper
@PlatformScoped(tables = {
    "prj_project", "prj_project_revision", "prj_project_pur_line", "prj_project_sale_line", "prj_project_approval"
})
public interface ProjectLifecycleMapper {
    /** 按目标动作锁定项目头（含数据库当前 UTC 时间）。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project",
            actions = {"submit", "change", "terminate", "complete"})
    @Select("SELECT " + ProjectQueryMapper.HEAD + ", UTC_TIMESTAMP(6) databaseNow"
            + ProjectQueryMapper.ROOT + ProjectQueryMapper.TENANT + ProjectQueryMapper.PROJECT
            + " /*appnexus-bind:access*/ FOR UPDATE")
    Map<String, Object> lockHead(@Param("tenant") String tenant, @Param("id") String id,
                                 @Param("access") Predicate access);

    /** 锁定指定修订内容。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project",
            actions = {"submit", "change", "terminate", "complete"})
    @Select("SELECT " + ProjectQueryMapper.REVISION + " FROM prj_project_revision r"
            + " WHERE r.tenant_id = UUID_TO_BIN(#{tenant}) AND r.project_id = UUID_TO_BIN(#{id})"
            + " AND r.id = UUID_TO_BIN(#{revision}) FOR UPDATE")
    Map<String, Object> lockRevision(@Param("tenant") String tenant, @Param("id") String id,
                                     @Param("revision") String revision);

    /** 读取提交校验所需采购明细类别。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = {"submit", "change"})
    @Select("SELECT detail_category detailCategory FROM prj_project_pur_line"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND revision_id = UUID_TO_BIN(#{revision})")
    List<Map<String, Object>> purCategories(@Param("tenant") String tenant, @Param("id") String id,
                                            @Param("revision") String revision);

    /** 读取提交校验所需销售明细类别。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = {"submit", "change"})
    @Select("SELECT detail_category detailCategory FROM prj_project_sale_line"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND revision_id = UUID_TO_BIN(#{revision})")
    List<Map<String, Object>> saleCategories(@Param("tenant") String tenant, @Param("id") String id,
                                             @Param("revision") String revision);

    /** 冻结工作修订为 SUBMITTED。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = {"submit", "change"})
    @Update("UPDATE prj_project_revision SET revision_status = 'SUBMITTED', submitted_at = CURRENT_TIMESTAMP(6),"
            + " updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})"
            + " AND id = UUID_TO_BIN(#{revision}) AND revision_status = 'DRAFT'")
    int freezeRevision(@Param("tenant") String tenant, @Param("id") String id,
                       @Param("revision") String revision, @Param("actor") String actor);

    /** 更新项目头为待审批状态（尚未绑定工作流实例）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project",
            actions = {"submit", "change", "terminate"})
    @Update("""
            UPDATE prj_project
            SET pending_action = #{purpose}, approval_state = 'SUBMITTED', approval_round = #{round},
                approval_instance_id = NULL, approval_delivery_id = NULL,
                approval_applicant_id = UUID_TO_BIN(#{actor}),
                termination_date = #{terminationDate}, termination_reason = #{terminationReason},
                version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id}) AND version = #{version}
            """)
    int markSubmitting(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version,
                       @Param("purpose") String purpose, @Param("round") int round,
                       @Param("terminationDate") LocalDate terminationDate,
                       @Param("terminationReason") String terminationReason, @Param("actor") String actor);

    /** 回填流程实例标识到项目头。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project",
            actions = {"submit", "change", "terminate"})
    @Update("UPDATE prj_project SET approval_instance_id = #{instanceId}, updated_by = UUID_TO_BIN(#{actor}),"
            + " updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id})"
            + " AND version = #{basisVersion} AND approval_state = 'SUBMITTED'")
    int bindInstance(@Param("tenant") String tenant, @Param("id") String id, @Param("basisVersion") long basisVersion,
                     @Param("instanceId") String instanceId, @Param("actor") String actor);

    /** 插入审批轮次记录。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project",
            actions = {"submit", "change", "terminate"})
    @Insert("""
            INSERT INTO prj_project_approval(
                tenant_id, id, project_id, round_no, purpose, revision_id, basis_version,
                instance_id, applicant_id, submitted_at, created_by, updated_by)
            VALUES(
                UUID_TO_BIN(#{tenant}), UUID_TO_BIN(#{approvalId}), UUID_TO_BIN(#{id}), #{round},
                #{purpose}, UUID_TO_BIN(#{revision}), #{basisVersion}, #{instanceId},
                UUID_TO_BIN(#{actor}), CURRENT_TIMESTAMP(6), UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))
            """)
    int insertApproval(@Param("tenant") String tenant, @Param("id") String id, @Param("approvalId") String approvalId,
                       @Param("round") int round, @Param("purpose") String purpose,
                       @Param("revision") String revision, @Param("basisVersion") long basisVersion,
                       @Param("instanceId") String instanceId, @Param("actor") String actor);

    /** 复制当前生效修订作为变更草稿。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "change")
    @Insert("""
            INSERT INTO prj_project_revision(
                tenant_id, id, project_id, revision_kind, revision_status, base_revision_id,
                parent_project_id, project_name, project_date, project_mode, busi_type, trade_type, business_elements,
                company_id, department_id, staff_id, accounting_group_id, customer_id, supplier_id, truster_id,
                effective_date, expiry_date, currency, local_currency, local_rate, rate_source,
                report1_currency, report1_rate, report2_currency, report2_rate,
                purchase_amount, purchase_local_amount, purchase_report1_amount, purchase_report2_amount,
                sales_amount, sales_local_amount, sales_report1_amount, sales_report2_amount,
                remark, created_by, updated_by)
            SELECT tenant_id, UUID_TO_BIN(#{target}), project_id, 'CHANGE', 'DRAFT', id,
                parent_project_id, project_name, project_date, project_mode, busi_type, trade_type, business_elements,
                company_id, department_id, staff_id, accounting_group_id, customer_id, supplier_id, truster_id,
                effective_date, expiry_date, currency, local_currency, local_rate, rate_source,
                report1_currency, report1_rate, report2_currency, report2_rate,
                purchase_amount, purchase_local_amount, purchase_report1_amount, purchase_report2_amount,
                sales_amount, sales_local_amount, sales_report1_amount, sales_report2_amount,
                remark, UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor})
            FROM prj_project_revision
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})
              AND id = UUID_TO_BIN(#{source})
            """)
    int copyRevision(@Param("tenant") String tenant, @Param("id") String id, @Param("target") String target,
                     @Param("source") String source, @Param("actor") String actor);

    /** 复制采购明细到新变更修订（保留 line_key）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "change")
    @Insert("""
            INSERT INTO prj_project_pur_line(
                tenant_id, id, revision_id, line_key, sort_order, detail_category, linked_sale_line_key,
                product_id, hs_code, is_sample, expect_delivery_date,
                contract_qty, contract_unit_id, standard_qty, standard_unit_id, conversion_rate,
                tax_price, tax_amt, vat_rate, vat_amt, net_price, net_amt, std_amt, report1_amt, report2_amt,
                bright_cms_rate, bright_cms_price, bright_cms_amt, bright_cms_local_amt, bright_cms_report1_amt, bright_cms_report2_amt,
                dark_cms_rate, dark_cms_price, dark_cms_amt, dark_cms_local_amt, dark_cms_report1_amt, dark_cms_report2_amt,
                fob_amt, fob_local_amt, fob_report1_amt, fob_report2_amt,
                cif_amt, cif_local_amt, cif_report1_amt, cif_report2_amt,
                batch_no, produce_date, invalid_date, remark, created_by, updated_by)
            SELECT tenant_id, UUID_TO_BIN(UUID()), UUID_TO_BIN(#{target}), line_key, sort_order,
                detail_category, linked_sale_line_key, product_id, hs_code, is_sample, expect_delivery_date,
                contract_qty, contract_unit_id, standard_qty, standard_unit_id, conversion_rate,
                tax_price, tax_amt, vat_rate, vat_amt, net_price, net_amt, std_amt, report1_amt, report2_amt,
                bright_cms_rate, bright_cms_price, bright_cms_amt, bright_cms_local_amt, bright_cms_report1_amt, bright_cms_report2_amt,
                dark_cms_rate, dark_cms_price, dark_cms_amt, dark_cms_local_amt, dark_cms_report1_amt, dark_cms_report2_amt,
                fob_amt, fob_local_amt, fob_report1_amt, fob_report2_amt,
                cif_amt, cif_local_amt, cif_report1_amt, cif_report2_amt,
                batch_no, produce_date, invalid_date, remark, UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor})
            FROM prj_project_pur_line
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND revision_id = UUID_TO_BIN(#{source})
            """)
    int copyPurLines(@Param("tenant") String tenant, @Param("id") String id, @Param("target") String target,
                     @Param("source") String source, @Param("actor") String actor);

    /** 复制销售明细到新变更修订（保留 line_key）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "change")
    @Insert("""
            INSERT INTO prj_project_sale_line(
                tenant_id, id, revision_id, line_key, sort_order, detail_category, linked_pur_line_key,
                product_id, hs_code, is_sample, expect_delivery_date,
                contract_qty, contract_unit_id, standard_qty, standard_unit_id, conversion_rate,
                tax_price, tax_amt, vat_rate, vat_amt, net_price, net_amt, std_amt, report1_amt, report2_amt,
                bright_cms_rate, bright_cms_price, bright_cms_amt, bright_cms_local_amt, bright_cms_report1_amt, bright_cms_report2_amt,
                dark_cms_rate, dark_cms_price, dark_cms_amt, dark_cms_local_amt, dark_cms_report1_amt, dark_cms_report2_amt,
                fob_amt, fob_local_amt, fob_report1_amt, fob_report2_amt,
                cif_amt, cif_local_amt, cif_report1_amt, cif_report2_amt,
                batch_no, produce_date, invalid_date, remark, created_by, updated_by)
            SELECT tenant_id, UUID_TO_BIN(UUID()), UUID_TO_BIN(#{target}), line_key, sort_order,
                detail_category, linked_pur_line_key, product_id, hs_code, is_sample, expect_delivery_date,
                contract_qty, contract_unit_id, standard_qty, standard_unit_id, conversion_rate,
                tax_price, tax_amt, vat_rate, vat_amt, net_price, net_amt, std_amt, report1_amt, report2_amt,
                bright_cms_rate, bright_cms_price, bright_cms_amt, bright_cms_local_amt, bright_cms_report1_amt, bright_cms_report2_amt,
                dark_cms_rate, dark_cms_price, dark_cms_amt, dark_cms_local_amt, dark_cms_report1_amt, dark_cms_report2_amt,
                fob_amt, fob_local_amt, fob_report1_amt, fob_report2_amt,
                cif_amt, cif_local_amt, cif_report1_amt, cif_report2_amt,
                batch_no, produce_date, invalid_date, remark, UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor})
            FROM prj_project_sale_line
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND revision_id = UUID_TO_BIN(#{source})
            """)
    int copySaleLines(@Param("tenant") String tenant, @Param("id") String id, @Param("target") String target,
                      @Param("source") String source, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "change")
    @Update("UPDATE prj_project SET working_revision_id = UUID_TO_BIN(#{target}), pending_action = 'CHANGE',"
            + " approval_state = NULL, version = version + 1, updated_by = UUID_TO_BIN(#{actor}),"
            + " updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id}) AND version = #{version}")
    int startChange(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version,
                    @Param("target") String target, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "change")
    @Update("UPDATE prj_project_revision SET revision_status = 'DISCARDED', discard_reason = 'USER',"
            + " updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})"
            + " AND id = UUID_TO_BIN(#{revision}) AND revision_status = 'DRAFT'")
    int discardRevision(@Param("tenant") String tenant, @Param("id") String id,
                        @Param("revision") String revision, @Param("actor") String actor);

    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "change")
    @Update("UPDATE prj_project SET working_revision_id = NULL, pending_action = 'NONE', approval_state = NULL,"
            + " version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id}) AND version = #{version}")
    int discardChange(@Param("tenant") String tenant, @Param("id") String id,
                      @Param("version") long version, @Param("actor") String actor);

    /** 完结已生效项目。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "complete")
    @Update("UPDATE prj_project SET status = 'COMPLETED', pending_action = 'NONE',"
            + " completed_at = CURRENT_TIMESTAMP(6), version = version + 1,"
            + " updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id})"
            + " AND version = #{version} AND status = 'EFFECTIVE'")
    int complete(@Param("tenant") String tenant, @Param("id") String id,
                 @Param("version") long version, @Param("actor") String actor);

    /** 重开已完结项目（按到期判定落入 EFFECTIVE 或 EXPIRED）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "complete")
    @Update("UPDATE prj_project SET status = #{nextStatus}, pending_action = 'NONE',"
            + " version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id})"
            + " AND version = #{version} AND status = 'COMPLETED'")
    int reopen(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version,
               @Param("nextStatus") String nextStatus, @Param("actor") String actor);
}
