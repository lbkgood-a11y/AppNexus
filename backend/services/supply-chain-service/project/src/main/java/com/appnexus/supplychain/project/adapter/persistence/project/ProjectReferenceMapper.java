package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.project.api.project.ProjectReferences.ReferenceQuery;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 已生效项目引用查询 SQL 映射，供下游合同选择与保存时复核使用。
 */
@Mapper
@PlatformScoped(tables = {
    "prj_project", "prj_project_revision", "prj_project_pur_line", "prj_project_sale_line"
})
public interface ProjectReferenceMapper {
    String ELIGIBLE = """
            FROM prj_project p
            JOIN prj_project_revision r ON r.tenant_id = p.tenant_id AND r.project_id = p.id
              AND r.id = p.current_revision_id
            WHERE p.tenant_id = UUID_TO_BIN(#{tenant})
              AND (p.status = 'EFFECTIVE'
                   OR (p.status = 'TERMINATED' AND p.termination_date IS NOT NULL
                       AND #{query.businessDate} &lt; p.termination_date))
              AND r.effective_date &lt;= #{query.businessDate}
              AND r.expiry_date >= #{query.businessDate}
            """;
    String CRITERIA = """
            <if test="query.projectKind != null and query.projectKind != ''">AND p.project_kind = #{query.projectKind}</if>
            <if test="query.companyId != null">
              <bind name="companyKey" value="query.companyId.toString()" />
              AND p.company_id = UUID_TO_BIN(#{companyKey})
            </if>
            <if test="query.keyword != null and query.keyword != ''">
              AND (LOCATE(#{query.keyword}, p.project_no) > 0
                OR LOCATE(#{query.keyword}, r.project_name) > 0)
            </if>
            """;

    /** 引用分页总数。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "reference")
    @Select({"<script>", "SELECT COUNT(1) ", ELIGIBLE, CRITERIA, " /*appnexus-bind:access*/ ", "</script>"})
    long count(@Param("tenant") String tenant, @Param("query") ReferenceQuery query,
               @Param("access") Predicate access);

    /** 引用分页摘要列表。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "reference")
    @Select({"<script>",
            "SELECT BIN_TO_UUID(p.id) id, p.project_no projectNo, p.project_kind projectKind,",
            " r.project_name projectName, r.project_mode projectMode, p.revision_no revisionNo,",
            " BIN_TO_UUID(p.current_revision_id) revisionId, r.currency,",
            " r.effective_date effectiveDate, r.expiry_date expiryDate, p.trade_type tradeType,",
            " BIN_TO_UUID(p.company_id) companyId, BIN_TO_UUID(p.department_id) departmentId ",
            ELIGIBLE, CRITERIA, " /*appnexus-bind:access*/ ",
            "ORDER BY p.project_no ASC LIMIT #{query.pageSize} OFFSET #{offset}",
            "</script>"})
    List<Map<String, Object>> list(@Param("tenant") String tenant, @Param("query") ReferenceQuery query,
                                   @Param("offset") long offset, @Param("access") Predicate access);

    /** 下游保存复核单条项目摘要。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "reference")
    @Select({"<script>",
            "SELECT BIN_TO_UUID(p.id) id, p.project_no projectNo, p.project_kind projectKind,",
            " r.project_name projectName, r.project_mode projectMode, p.revision_no revisionNo,",
            " BIN_TO_UUID(p.current_revision_id) revisionId, r.currency,",
            " r.effective_date effectiveDate, r.expiry_date expiryDate, p.trade_type tradeType ",
            ELIGIBLE, " AND p.id = UUID_TO_BIN(#{id}) AND p.revision_no = #{revisionNo} /*appnexus-bind:access*/ ",
            "</script>"})
    Map<String, Object> requireHead(@Param("tenant") String tenant, @Param("id") String id,
                                    @Param("revisionNo") int revisionNo, @Param("query") ReferenceQuery query,
                                    @Param("access") Predicate access);

    /** 读取指定当前生效修订的采购明细引用行。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "reference")
    @Select({"<script>",
            "SELECT BIN_TO_UUID(l.line_key) lineKey, l.detail_category detailCategory,",
            " BIN_TO_UUID(l.product_id) productId, l.hs_code hsCode, l.contract_qty contractQty,",
            " BIN_TO_UUID(l.contract_unit_id) contractUnitId, l.standard_qty standardQty,",
            " BIN_TO_UUID(l.standard_unit_id) standardUnitId, l.conversion_rate conversionRate,",
            " l.tax_price unitPrice, l.vat_rate taxRate, l.tax_amt taxAmt",
            " FROM prj_project_pur_line l",
            " JOIN prj_project_revision r ON r.tenant_id = l.tenant_id AND r.id = l.revision_id",
            " JOIN prj_project p ON p.tenant_id = r.tenant_id AND p.id = r.project_id",
            " WHERE l.tenant_id = UUID_TO_BIN(#{tenant}) AND l.revision_id = UUID_TO_BIN(#{revision})",
            " <if test=\"lineKey != null\">AND l.line_key = UUID_TO_BIN(#{lineKey})</if>",
            " /*appnexus-bind:access*/ ORDER BY l.sort_order ASC",
            "</script>"})
    List<Map<String, Object>> purLines(@Param("tenant") String tenant, @Param("revision") String revision,
                                       @Param("lineKey") String lineKey, @Param("access") Predicate access);

    /** 读取指定当前生效修订的销售明细引用行。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.project", actions = "reference")
    @Select({"<script>",
            "SELECT BIN_TO_UUID(l.line_key) lineKey, l.detail_category detailCategory,",
            " BIN_TO_UUID(l.product_id) productId, l.hs_code hsCode, l.contract_qty contractQty,",
            " BIN_TO_UUID(l.contract_unit_id) contractUnitId, l.standard_qty standardQty,",
            " BIN_TO_UUID(l.standard_unit_id) standardUnitId, l.conversion_rate conversionRate,",
            " l.tax_price unitPrice, l.vat_rate taxRate, l.tax_amt taxAmt",
            " FROM prj_project_sale_line l",
            " JOIN prj_project_revision r ON r.tenant_id = l.tenant_id AND r.id = l.revision_id",
            " JOIN prj_project p ON p.tenant_id = r.tenant_id AND p.id = r.project_id",
            " WHERE l.tenant_id = UUID_TO_BIN(#{tenant}) AND l.revision_id = UUID_TO_BIN(#{revision})",
            " <if test=\"lineKey != null\">AND l.line_key = UUID_TO_BIN(#{lineKey})</if>",
            " /*appnexus-bind:access*/ ORDER BY l.sort_order ASC",
            "</script>"})
    List<Map<String, Object>> saleLines(@Param("tenant") String tenant, @Param("revision") String revision,
                                        @Param("lineKey") String lineKey, @Param("access") Predicate access);
}
