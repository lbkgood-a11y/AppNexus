package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.project.application.project.PreparedProjectRevision;
import com.appnexus.supplychain.project.application.project.PreparedProjectRevision.PreparedLine;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 业务项目草稿增删改、采购复制到销售及父项目祖先链查询 SQL 映射。
 */
@Mapper
@PlatformScoped(tables = {
    "prj_project", "prj_project_revision", "prj_project_pur_line", "prj_project_sale_line"
})
public interface ProjectDraftWriteMapper {
    String TENANT = " tenant_id = UUID_TO_BIN(#{tenant}) ";

    /** 锁定待编辑项目头（含 update 范围谓词）。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "update")
    @Select("SELECT " + ProjectQueryMapper.HEAD + ProjectQueryMapper.ROOT + ProjectQueryMapper.TENANT
            + ProjectQueryMapper.PROJECT + " /*appnexus-bind:access*/ FOR UPDATE")
    Map<String, Object> lockForUpdate(@Param("tenant") String tenant, @Param("id") String id,
                                      @Param("access") Predicate access);

    /** 锁定待删除项目头（含 delete 范围谓词）。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "delete")
    @Select("SELECT " + ProjectQueryMapper.HEAD + ProjectQueryMapper.ROOT + ProjectQueryMapper.TENANT
            + ProjectQueryMapper.PROJECT + " /*appnexus-bind:access*/ FOR UPDATE")
    Map<String, Object> lockForDelete(@Param("tenant") String tenant, @Param("id") String id,
                                      @Param("access") Predicate access);

    /** 查询指定项目的当前治理修订父项目 UUID（供防环校验）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "list")
    @Select("SELECT BIN_TO_UUID(r.parent_project_id)"
            + " FROM prj_project p"
            + " JOIN prj_project_revision r ON r.tenant_id = p.tenant_id AND r.project_id = p.id"
            + "  AND r.id = COALESCE(p.current_revision_id, p.working_revision_id)"
            + " WHERE p.tenant_id = UUID_TO_BIN(#{tenant}) AND p.id = UUID_TO_BIN(#{id})")
    String findParentProjectId(@Param("tenant") String tenant, @Param("id") String id);

    /** 判断指定项目在当前租户是否存在（供父项目有效性核验）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "list")
    @Select("SELECT p.status FROM prj_project p WHERE p.tenant_id = UUID_TO_BIN(#{tenant}) AND p.id = UUID_TO_BIN(#{id})")
    String findProjectStatus(@Param("tenant") String tenant, @Param("id") String id);

    /** 新建项目头。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "create")
    @Insert("""
            INSERT INTO prj_project(tenant_id, id, project_no, project_kind, trade_type, status, pending_action,
                approval_round, revision_no, company_id, department_id, staff_id, version, created_by, updated_by)
            VALUES(UUID_TO_BIN(#{tenant}), UUID_TO_BIN(#{id}), #{r.projectNo}, #{kind}, #{r.tradeType}, 'DRAFT',
                'CREATE', 0, 0, UUID_TO_BIN(#{company}), UUID_TO_BIN(#{department}), UUID_TO_BIN(#{staff}), 0,
                UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))
            """)
    int insertHead(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
                   @Param("kind") String kind, @Param("company") String company,
                   @Param("department") String department, @Param("staff") String staff,
                   @Param("r") PreparedProjectRevision revision);

    /** 新建时关联首个工作修订指针。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "create")
    @Update("UPDATE prj_project SET working_revision_id = UUID_TO_BIN(#{revision}) WHERE" + TENANT
            + " AND id = UUID_TO_BIN(#{id})")
    int linkWorking(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    /** 更新项目头治理列与乐观锁版本（保留创建审计）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Update("""
            UPDATE prj_project
            SET trade_type = #{r.tradeType}, company_id = UUID_TO_BIN(#{company}),
                department_id = UUID_TO_BIN(#{department}), staff_id = UUID_TO_BIN(#{staff}),
                version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id}) AND version = #{version}
            """)
    int updateHead(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version,
                   @Param("actor") String actor, @Param("company") String company,
                   @Param("department") String department, @Param("staff") String staff,
                   @Param("r") PreparedProjectRevision revision);

    /** 仅递增项目头乐观锁与更新审计（如复制明细后）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Update("""
            UPDATE prj_project
            SET version = version + 1, updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id}) AND version = #{version}
            """)
    int bumpVersion(@Param("tenant") String tenant, @Param("id") String id,
                    @Param("version") long version, @Param("actor") String actor);

    /** 插入首个工作修订。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "create")
    @Insert("""
            <script>
            INSERT INTO prj_project_revision(
                tenant_id, id, project_id, revision_kind, revision_status, parent_project_id,
                project_name, project_date, project_mode, busi_type, trade_type, business_elements,
                company_id, department_id, staff_id, accounting_group_id, customer_id, supplier_id, truster_id,
                effective_date, expiry_date, currency, local_currency, local_rate, rate_source,
                report1_currency, report1_rate, report2_currency, report2_rate,
                purchase_amount, purchase_local_amount, purchase_report1_amount, purchase_report2_amount,
                sales_amount, sales_local_amount, sales_report1_amount, sales_report2_amount,
                remark, change_reason, created_by, updated_by)
            VALUES(
                UUID_TO_BIN(#{tenant}), UUID_TO_BIN(#{revision}), UUID_TO_BIN(#{id}), 'CREATE', 'DRAFT',
                <if test="parent != null">UUID_TO_BIN(#{parent})</if><if test="parent == null">NULL</if>,
                #{r.projectName}, #{r.projectDate}, #{mode}, #{r.busiType}, #{r.tradeType}, #{elements},
                UUID_TO_BIN(#{company}), UUID_TO_BIN(#{department}), UUID_TO_BIN(#{staff}),
                <if test="acctGroup != null">UUID_TO_BIN(#{acctGroup})</if><if test="acctGroup == null">NULL</if>,
                <if test="customer != null">UUID_TO_BIN(#{customer})</if><if test="customer == null">NULL</if>,
                <if test="supplier != null">UUID_TO_BIN(#{supplier})</if><if test="supplier == null">NULL</if>,
                <if test="truster != null">UUID_TO_BIN(#{truster})</if><if test="truster == null">NULL</if>,
                #{r.effectiveDate}, #{r.expiryDate}, #{r.rates.currency}, #{r.rates.localCurrency}, #{r.rates.localRate},
                'MANUAL', #{r.rates.report1Currency}, #{r.rates.report1Rate},
                #{r.rates.report2Currency}, #{r.rates.report2Rate},
                #{r.purchaseTotals.original}, #{r.purchaseTotals.local},
                #{r.purchaseTotals.report1}, #{r.purchaseTotals.report2},
                #{r.salesTotals.original}, #{r.salesTotals.local},
                #{r.salesTotals.report1}, #{r.salesTotals.report2},
                #{r.remark}, #{r.changeReason}, UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))
            </script>
            """)
    int insertRevision(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision,
                       @Param("actor") String actor, @Param("parent") String parent, @Param("mode") String mode,
                       @Param("elements") String elements, @Param("company") String company,
                       @Param("department") String department, @Param("staff") String staff,
                       @Param("acctGroup") String acctGroup, @Param("customer") String customer,
                       @Param("supplier") String supplier, @Param("truster") String truster,
                       @Param("r") PreparedProjectRevision data);

    /** 替换工作修订内容。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Update("""
            <script>
            UPDATE prj_project_revision SET
                parent_project_id = <if test="parent != null">UUID_TO_BIN(#{parent})</if><if test="parent == null">NULL</if>,
                project_name = #{r.projectName}, project_date = #{r.projectDate}, project_mode = #{mode},
                busi_type = #{r.busiType}, trade_type = #{r.tradeType}, business_elements = #{elements},
                company_id = UUID_TO_BIN(#{company}), department_id = UUID_TO_BIN(#{department}),
                staff_id = UUID_TO_BIN(#{staff}),
                accounting_group_id = <if test="acctGroup != null">UUID_TO_BIN(#{acctGroup})</if><if test="acctGroup == null">NULL</if>,
                customer_id = <if test="customer != null">UUID_TO_BIN(#{customer})</if><if test="customer == null">NULL</if>,
                supplier_id = <if test="supplier != null">UUID_TO_BIN(#{supplier})</if><if test="supplier == null">NULL</if>,
                truster_id = <if test="truster != null">UUID_TO_BIN(#{truster})</if><if test="truster == null">NULL</if>,
                effective_date = #{r.effectiveDate}, expiry_date = #{r.expiryDate},
                currency = #{r.rates.currency}, local_currency = #{r.rates.localCurrency}, local_rate = #{r.rates.localRate},
                report1_currency = #{r.rates.report1Currency}, report1_rate = #{r.rates.report1Rate},
                report2_currency = #{r.rates.report2Currency}, report2_rate = #{r.rates.report2Rate},
                purchase_amount = #{r.purchaseTotals.original}, purchase_local_amount = #{r.purchaseTotals.local},
                purchase_report1_amount = #{r.purchaseTotals.report1}, purchase_report2_amount = #{r.purchaseTotals.report2},
                sales_amount = #{r.salesTotals.original}, sales_local_amount = #{r.salesTotals.local},
                sales_report1_amount = #{r.salesTotals.report1}, sales_report2_amount = #{r.salesTotals.report2},
                remark = #{r.remark}, change_reason = #{r.changeReason},
                updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})
              AND id = UUID_TO_BIN(#{revision}) AND revision_status = 'DRAFT'
            </script>
            """)
    int updateRevision(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision,
                       @Param("actor") String actor, @Param("parent") String parent, @Param("mode") String mode,
                       @Param("elements") String elements, @Param("company") String company,
                       @Param("department") String department, @Param("staff") String staff,
                       @Param("acctGroup") String acctGroup, @Param("customer") String customer,
                       @Param("supplier") String supplier, @Param("truster") String truster,
                       @Param("r") PreparedProjectRevision data);

    /** 清空工作修订采购明细。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Delete("DELETE FROM prj_project_pur_line WHERE tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND revision_id = UUID_TO_BIN(#{revision})")
    int deletePurLines(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    /** 清空工作修订销售明细。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Delete("DELETE FROM prj_project_sale_line WHERE tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND revision_id = UUID_TO_BIN(#{revision})")
    int deleteSaleLines(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    /** 插入采购明细行。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = {"create", "update"})
    @Insert("""
            <script>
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
            VALUES(
                UUID_TO_BIN(#{tenant}), UUID_TO_BIN(#{lineId}), UUID_TO_BIN(#{revision}), UUID_TO_BIN(#{lineKey}),
                #{l.sortOrder}, #{category},
                <if test="linked != null">UUID_TO_BIN(#{linked})</if><if test="linked == null">NULL</if>,
                UUID_TO_BIN(#{product}), #{l.hsCode}, #{l.isSample}, #{l.expectDeliveryDate},
                #{l.amounts.contractQty}, UUID_TO_BIN(#{contractUnit}), #{l.amounts.standardQty},
                UUID_TO_BIN(#{standardUnit}), #{l.amounts.conversionRate},
                #{l.amounts.taxPrice}, #{l.amounts.taxAmt}, #{l.amounts.vatRate}, #{l.amounts.vatAmt},
                #{l.amounts.netPrice}, #{l.amounts.netAmt}, #{l.amounts.stdAmt}, #{l.amounts.report1Amt}, #{l.amounts.report2Amt},
                #{l.amounts.brightCmsRate}, #{l.amounts.brightCmsPrice}, #{l.amounts.brightCmsAmt},
                #{l.amounts.brightCmsLocalAmt}, #{l.amounts.brightCmsReport1Amt}, #{l.amounts.brightCmsReport2Amt},
                #{l.amounts.darkCmsRate}, #{l.amounts.darkCmsPrice}, #{l.amounts.darkCmsAmt},
                #{l.amounts.darkCmsLocalAmt}, #{l.amounts.darkCmsReport1Amt}, #{l.amounts.darkCmsReport2Amt},
                #{l.amounts.fobAmt}, #{l.amounts.fobLocalAmt}, #{l.amounts.fobReport1Amt}, #{l.amounts.fobReport2Amt},
                #{l.amounts.cifAmt}, #{l.amounts.cifLocalAmt}, #{l.amounts.cifReport1Amt}, #{l.amounts.cifReport2Amt},
                #{l.batchNo}, #{l.produceDate}, #{l.invalidDate}, #{l.remark},
                UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))
            </script>
            """)
    int insertPurLine(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision,
                      @Param("lineId") String lineId, @Param("lineKey") String lineKey,
                      @Param("category") String category, @Param("linked") String linked,
                      @Param("product") String product, @Param("contractUnit") String contractUnit,
                      @Param("standardUnit") String standardUnit, @Param("actor") String actor,
                      @Param("l") PreparedLine line);

    /** 插入销售明细行。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = {"create", "update"})
    @Insert("""
            <script>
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
            VALUES(
                UUID_TO_BIN(#{tenant}), UUID_TO_BIN(#{lineId}), UUID_TO_BIN(#{revision}), UUID_TO_BIN(#{lineKey}),
                #{l.sortOrder}, #{category},
                <if test="linked != null">UUID_TO_BIN(#{linked})</if><if test="linked == null">NULL</if>,
                UUID_TO_BIN(#{product}), #{l.hsCode}, #{l.isSample}, #{l.expectDeliveryDate},
                #{l.amounts.contractQty}, UUID_TO_BIN(#{contractUnit}), #{l.amounts.standardQty},
                UUID_TO_BIN(#{standardUnit}), #{l.amounts.conversionRate},
                #{l.amounts.taxPrice}, #{l.amounts.taxAmt}, #{l.amounts.vatRate}, #{l.amounts.vatAmt},
                #{l.amounts.netPrice}, #{l.amounts.netAmt}, #{l.amounts.stdAmt}, #{l.amounts.report1Amt}, #{l.amounts.report2Amt},
                #{l.amounts.brightCmsRate}, #{l.amounts.brightCmsPrice}, #{l.amounts.brightCmsAmt},
                #{l.amounts.brightCmsLocalAmt}, #{l.amounts.brightCmsReport1Amt}, #{l.amounts.brightCmsReport2Amt},
                #{l.amounts.darkCmsRate}, #{l.amounts.darkCmsPrice}, #{l.amounts.darkCmsAmt},
                #{l.amounts.darkCmsLocalAmt}, #{l.amounts.darkCmsReport1Amt}, #{l.amounts.darkCmsReport2Amt},
                #{l.amounts.fobAmt}, #{l.amounts.fobLocalAmt}, #{l.amounts.fobReport1Amt}, #{l.amounts.fobReport2Amt},
                #{l.amounts.cifAmt}, #{l.amounts.cifLocalAmt}, #{l.amounts.cifReport1Amt}, #{l.amounts.cifReport2Amt},
                #{l.batchNo}, #{l.produceDate}, #{l.invalidDate}, #{l.remark},
                UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor}))
            </script>
            """)
    int insertSaleLine(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision,
                       @Param("lineId") String lineId, @Param("lineKey") String lineKey,
                       @Param("category") String category, @Param("linked") String linked,
                       @Param("product") String product, @Param("contractUnit") String contractUnit,
                       @Param("standardUnit") String standardUnit, @Param("actor") String actor,
                       @Param("l") PreparedLine line);

    /** 将工作修订中的采购明细复制为销售明细（建立 linked_pur_line_key）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Insert("""
            <script>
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
            SELECT
                l.tenant_id, UUID_TO_BIN(UUID()), l.revision_id, UUID_TO_BIN(UUID()),
                #{baseSort} + l.sort_order,
                <choose>
                  <when test="saleCategory != null">#{saleCategory}</when>
                  <otherwise>CASE WHEN l.detail_category = 'PUR110' THEN 'SALE110' ELSE 'SALE120' END</otherwise>
                </choose>,
                l.line_key, l.product_id, l.hs_code, l.is_sample, l.expect_delivery_date,
                l.contract_qty, l.contract_unit_id, l.standard_qty, l.standard_unit_id, l.conversion_rate,
                l.tax_price, l.tax_amt, l.vat_rate, l.vat_amt, l.net_price, l.net_amt, l.std_amt, l.report1_amt, l.report2_amt,
                l.bright_cms_rate, l.bright_cms_price, l.bright_cms_amt, l.bright_cms_local_amt, l.bright_cms_report1_amt, l.bright_cms_report2_amt,
                l.dark_cms_rate, l.dark_cms_price, l.dark_cms_amt, l.dark_cms_local_amt, l.dark_cms_report1_amt, l.dark_cms_report2_amt,
                l.fob_amt, l.fob_local_amt, l.fob_report1_amt, l.fob_report2_amt,
                l.cif_amt, l.cif_local_amt, l.cif_report1_amt, l.cif_report2_amt,
                l.batch_no, l.produce_date, l.invalid_date, l.remark,
                UUID_TO_BIN(#{actor}), UUID_TO_BIN(#{actor})
            FROM prj_project_pur_line l
            WHERE l.tenant_id = UUID_TO_BIN(#{tenant}) AND l.revision_id = UUID_TO_BIN(#{revision})
            ORDER BY l.sort_order, l.id
            </script>
            """)
    int copyPurToSaleLines(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision,
                           @Param("baseSort") int baseSort, @Param("saleCategory") String saleCategory,
                           @Param("actor") String actor);

    /** 查询当前修订销售明细最大排序值。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Select("SELECT COALESCE(MAX(sort_order), 0) FROM prj_project_sale_line"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND revision_id = UUID_TO_BIN(#{revision})")
    int maxSaleSort(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    /** 按销售明细实时汇总回写修订头销售总额。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "update")
    @Update("""
            UPDATE prj_project_revision r
            SET sales_amount = COALESCE((SELECT SUM(tax_amt) FROM prj_project_sale_line l
                    WHERE l.tenant_id = r.tenant_id AND l.revision_id = r.id), 0),
                sales_local_amount = (SELECT SUM(std_amt) FROM prj_project_sale_line l
                    WHERE l.tenant_id = r.tenant_id AND l.revision_id = r.id),
                sales_report1_amount = (SELECT SUM(report1_amt) FROM prj_project_sale_line l
                    WHERE l.tenant_id = r.tenant_id AND l.revision_id = r.id),
                sales_report2_amount = (SELECT SUM(report2_amt) FROM prj_project_sale_line l
                    WHERE l.tenant_id = r.tenant_id AND l.revision_id = r.id),
                updated_by = UUID_TO_BIN(#{actor}), updated_at = CURRENT_TIMESTAMP(6)
            WHERE r.tenant_id = UUID_TO_BIN(#{tenant}) AND r.project_id = UUID_TO_BIN(#{id})
              AND r.id = UUID_TO_BIN(#{revision}) AND r.revision_status = 'DRAFT'
            """)
    int recomputeSaleTotals(@Param("tenant") String tenant, @Param("id") String id,
                            @Param("revision") String revision, @Param("actor") String actor);

    /** 物理删除草稿项目（顺序：明细 → 解除头指针 → 修订 → 头）。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "delete")
    @Delete("DELETE FROM prj_project_pur_line WHERE tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND revision_id = UUID_TO_BIN(#{revision})")
    int deleteDraftPurLines(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "delete")
    @Delete("DELETE FROM prj_project_sale_line WHERE tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND revision_id = UUID_TO_BIN(#{revision})")
    int deleteDraftSaleLines(@Param("tenant") String tenant, @Param("id") String id, @Param("revision") String revision);

    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "delete")
    @Update("UPDATE prj_project SET working_revision_id = NULL WHERE tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND id = UUID_TO_BIN(#{id}) AND version = #{version}")
    int clearWorkingPointer(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version);

    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "delete")
    @Delete("DELETE FROM prj_project_revision WHERE tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND project_id = UUID_TO_BIN(#{id})")
    int deleteDraftRevisions(@Param("tenant") String tenant, @Param("id") String id);

    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.project", actions = "delete")
    @Delete("DELETE FROM prj_project WHERE tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND id = UUID_TO_BIN(#{id}) AND status = 'DRAFT' AND version = #{version}")
    int deleteHead(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version);
}
