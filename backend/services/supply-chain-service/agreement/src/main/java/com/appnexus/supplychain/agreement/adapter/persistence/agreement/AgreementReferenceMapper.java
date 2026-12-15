package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import static com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementQueryMapper.AGREEMENT;
import static com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementQueryMapper.ROOT;
import static com.appnexus.supplychain.agreement.adapter.persistence.agreement.AgreementQueryMapper.TENANT;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import com.appnexus.supplychain.agreement.api.agreement.AgreementReferences.ReferenceQuery;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 引用列表、总数和下游保存复核共用当前修订、有效期、客商与授权过滤。 */
@Mapper
@PlatformScoped(tables = {"agr_agreement", "agr_agreement_revision", "agr_agreement_line"})
public interface AgreementReferenceMapper {
    String CURRENT = """
            JOIN agr_agreement_revision r ON r.tenant_id = a.tenant_id AND r.agreement_id = a.id
              AND r.id = a.current_revision_id AND r.revision_no = a.revision_no
            """;
    String SUMMARY = """
            BIN_TO_UUID(a.id) agreementId, a.agreement_no agreementNo, a.agreement_type agreementType,
            a.revision_no revisionNo, BIN_TO_UUID(r.counterparty_id) counterpartyId,
            BIN_TO_UUID(r.supplier_id) supplierId,
            CASE WHEN #{query.side} = 'SALES' THEN #{partner} ELSE BIN_TO_UUID(r.customer_id) END customerId,
            BIN_TO_UUID(a.company_id) companyId, r.currency, r.effective_date effectiveDate, r.expiry_date expiryDate
            """;
    String CRITERIA = """
            AND r.revision_status = 'EFFECTIVE'
            AND (a.status = 'EFFECTIVE' OR (a.status = 'TERMINATED' AND #{query.businessDate} &lt; a.termination_date))
            AND #{query.businessDate} BETWEEN r.effective_date AND r.expiry_date
            <choose>
              <when test="query.side == 'PURCHASE'">
                AND a.agreement_type IN ('PURCHASE', 'TRIPARTITE') AND r.supplier_id = UUID_TO_BIN(#{partner})
              </when>
              <when test="query.side == 'SALES'">
                AND ((a.agreement_type = 'SALES' AND r.customer_id = UUID_TO_BIN(#{partner}))
                  OR (a.agreement_type = 'TRIPARTITE' AND EXISTS (
                    SELECT 1 FROM agr_agreement_line customer
                    WHERE customer.tenant_id = r.tenant_id AND customer.revision_id = r.id
                      AND customer.customer_id = UUID_TO_BIN(#{partner}))))
              </when>
              <otherwise>AND 1 = 0</otherwise>
            </choose>
            <if test="query.agreementType != null">AND a.agreement_type = #{query.agreementType}</if>
            <if test="query.counterpartyId != null">
              <bind name="counterpartyKey" value="query.counterpartyId.toString()" />
              AND r.counterparty_id = UUID_TO_BIN(#{counterpartyKey})
            </if>
            <if test="query.companyId != null">
              <bind name="companyKey" value="query.companyId.toString()" />
              AND a.company_id = UUID_TO_BIN(#{companyKey})
            </if>
            <if test="query.keyword != null and query.keyword != ''">
              AND (LOCATE(#{query.keyword}, a.agreement_no) > 0
                OR LOCATE(#{query.keyword}, r.counter_agreement_no) > 0)
            </if>
            """;

    /** @param tenant 可信租户 @param query 授权查询条件 @param partner 该侧客商 UUID @param access 公共范围谓词 @return 授权总数 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "reference")
    @Select({"<script> SELECT COUNT(*) ", ROOT, CURRENT, TENANT, CRITERIA, " /*appnexus-bind:access*/ ", "</script>"})
    long count(@Param("tenant") String tenant, @Param("query") ReferenceQuery query,
               @Param("partner") String partner, @Param("access") Predicate access);

    /** @param tenant 可信租户 @param query 过滤和分页 @param partner 该侧客商 UUID @param offset 起始行偏移 @param access 公共范围谓词 @return 授权页 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "reference")
    @Select({"<script> SELECT ", SUMMARY, ROOT, CURRENT, TENANT, CRITERIA, " /*appnexus-bind:access*/ ",
            "ORDER BY a.agreement_no, a.id LIMIT #{query.pageSize} OFFSET #{offset}</script>"})
    List<Map<String, Object>> list(@Param("tenant") String tenant, @Param("query") ReferenceQuery query,
            @Param("partner") String partner, @Param("offset") long offset, @Param("access") Predicate access);

    /** 按授权范围锁定当前版本；外层下游事务可持有共享锁直至其保存提交。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "reference")
    @Select({"<script> SELECT ", SUMMARY, ROOT, CURRENT, TENANT, AGREEMENT, CRITERIA, " /*appnexus-bind:access*/ ", " FOR SHARE</script>"})
    Map<String, Object> lockCurrent(@Param("tenant") String tenant, @Param("id") String id,
            @Param("query") ReferenceQuery query, @Param("partner") String partner,
            @Param("access") Predicate access);

    /** 只从已复核的当前修订读取该侧价格。三方销售还须以行上存储的有效客户过滤。 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "reference")
    @Select({"<script> SELECT BIN_TO_UUID(l.line_key) lineKey, BIN_TO_UUID(l.product_id) productId,",
            "BIN_TO_UUID(l.unit_id) unitId, l.quantity,",
            "<choose><when test=\"query.side == 'PURCHASE'\">l.purchase_unit_price unitPrice, l.purchase_tax_rate taxRate</when>",
            "<otherwise>l.sales_unit_price unitPrice, l.sales_tax_rate taxRate</otherwise></choose>",
            ROOT, CURRENT, "JOIN agr_agreement_line l ON l.tenant_id = r.tenant_id AND l.revision_id = r.id",
            TENANT, AGREEMENT, CRITERIA, " /*appnexus-bind:access*/ ",
            "<if test=\"query.side == 'SALES'\">AND (a.agreement_type = 'SALES' OR l.customer_id = UUID_TO_BIN(#{partner}))</if>",
            "<if test=\"lineKey != null\">AND l.line_key = UUID_TO_BIN(#{lineKey})</if>",
            "ORDER BY l.sort_order, l.id FOR SHARE</script>"})
    List<Map<String, Object>> lines(@Param("tenant") String tenant, @Param("id") String id,
            @Param("query") ReferenceQuery query, @Param("partner") String partner,
            @Param("lineKey") String lineKey, @Param("access") Predicate access);
}
