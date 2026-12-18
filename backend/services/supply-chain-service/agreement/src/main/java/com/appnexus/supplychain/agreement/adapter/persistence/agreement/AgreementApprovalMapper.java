package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.time.LocalDate;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 协议审批固定语句。冻结记录读取和终态回写依赖租户及协议键技术操作许可，
 * 可在无 HTTP 会话的工作流交付事务中执行；回写条件包含版本、实例、申请人、状态和交付标识。
 */
@Mapper
@PlatformScoped(tables = {"agr_agreement", "agr_agreement_revision", "agr_agreement_approval"})
public interface AgreementApprovalMapper {
    String AUTHORITY = "system.supplychain.agreement.approval";
    String TENANT = " tenant_id = UUID_TO_BIN(#{tenant}) ";
    String AGREEMENT = " AND id = UUID_TO_BIN(#{id}) ";
    String REVISION = " AND agreement_id = UUID_TO_BIN(#{id}) AND id = UUID_TO_BIN(#{revision}) ";
    /** 终态交付前必须再次满足的条件：同一版本、同一实例、同一申请人、仍在审批中且尚未签发。 */
    String FROZEN = " AND version = #{version} AND approval_instance_id = #{instance}"
            + " AND approval_applicant_id = UUID_TO_BIN(#{actor}) AND approval_state = 'SUBMITTED'"
            + " AND approval_delivery_id IS NULL AND pending_action = #{purpose}";

    /**
     * 查询唯一冻结轮次及其治理修订，不读取明细、条款和受保护原文；交付时以行锁串行化回写。
     * @param tenant 可信租户 @param id 协议 UUID @param lock 是否加行锁
     * @return 协议头、治理修订摘要和数据库当前 UTC 时间
     */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.approval", serviceKeys = {"id"}, serviceRead = true)
    @Select("<script> SELECT " + AgreementQueryMapper.HEAD + """
            , a.approval_round approvalRound, a.approval_instance_id approvalInstanceId,
            a.approval_delivery_id approvalDeliveryId, BIN_TO_UUID(a.approval_applicant_id) approvalApplicantId,
            cur.basis_version approvalBasisVersion,
            r.currency, r.effective_date effectiveDate, r.expiry_date expiryDate, r.change_reason changeReason,
            r.purchase_amount purchaseAmount, r.sales_amount salesAmount,
            BIN_TO_UUID(r.company_id) revisionCompanyId, BIN_TO_UUID(r.department_id) revisionDepartmentId,
            BIN_TO_UUID(r.staff_id) revisionStaffId, UTC_TIMESTAMP(6) databaseNow
            FROM agr_agreement a
            JOIN agr_agreement_approval cur ON cur.tenant_id = a.tenant_id AND cur.agreement_id = a.id
             AND cur.round_no = a.approval_round
            JOIN agr_agreement_revision r ON r.tenant_id = a.tenant_id AND r.agreement_id = a.id
             AND r.id = COALESCE(a.working_revision_id, a.current_revision_id)
            WHERE a.tenant_id = UUID_TO_BIN(#{tenant}) AND a.id = UUID_TO_BIN(#{id}) AND a.approval_state IS NOT NULL
            <if test="lock">FOR UPDATE</if>
            </script>""")
    Map<String, Object> approval(@Param("tenant") String tenant, @Param("id") String id,
            @Param("lock") boolean lock);

    /** 变更通过时封存原生效修订；必须先于新修订生效，以满足生效修订唯一约束，并复核协议头当前申请人。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE agr_agreement_revision SET revision_status = 'SUPERSEDED', updated_by = NULL,"
            + " updated_at = CURRENT_TIMESTAMP(6) WHERE" + TENANT + REVISION + " AND revision_status = 'EFFECTIVE'"
            + " AND EXISTS (SELECT 1 FROM agr_agreement h WHERE h.tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND h.id = UUID_TO_BIN(#{id}) AND h.approval_applicant_id = UUID_TO_BIN(#{actor})"
            + " AND h.approval_state = 'SUBMITTED')")
    int supersede(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
            @Param("revision") String revision);

    /** 驳回或撤回后工作修订回到草稿，可修改后重新提交；复核协议头当前申请人与提交态。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE agr_agreement_revision SET revision_status = 'DRAFT', updated_by = NULL,"
            + " updated_at = CURRENT_TIMESTAMP(6) WHERE" + TENANT + REVISION + " AND revision_status = 'SUBMITTED'"
            + " AND EXISTS (SELECT 1 FROM agr_agreement h WHERE h.tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND h.id = UUID_TO_BIN(#{id}) AND h.approval_applicant_id = UUID_TO_BIN(#{actor})"
            + " AND h.approval_state = 'SUBMITTED')")
    int rejectRevision(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
            @Param("revision") String revision);

    /** 审批通过时工作修订生效并分配版本号；提交和终审时间由数据库生成，复核协议头当前申请人与提交态。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE agr_agreement_revision SET revision_status = 'EFFECTIVE', revision_no = #{revisionNo},"
            + " approved_at = CURRENT_TIMESTAMP(6), effective_at = CURRENT_TIMESTAMP(6), updated_by = NULL,"
            + " updated_at = CURRENT_TIMESTAMP(6) WHERE" + TENANT + REVISION + " AND revision_status = 'SUBMITTED'"
            + " AND EXISTS (SELECT 1 FROM agr_agreement h WHERE h.tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND h.id = UUID_TO_BIN(#{id}) AND h.approval_applicant_id = UUID_TO_BIN(#{actor})"
            + " AND h.approval_state = 'SUBMITTED')")
    int effectRevision(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
            @Param("revision") String revision, @Param("revisionNo") int revisionNo);

    /**
     * 一次性签发协议头终态。系统交付没有可信账号，修改人为空；影响行数不等于一即表示依据已变化。
     * @param tenant 可信租户 @param id 协议 UUID @param actor 交付身份 @param version 审批依据版本
     * @param instance 本轮流程实例 @param delivery 交付幂等标识 @param result 终态 @param purpose 本轮用途
     * @param status 终态后的业务状态 @param pendingAction 终态后的待处理事项
     * @param currentRevision 终态后的当前生效修订 @param workingRevision 终态后的工作修订
     * @param revisionNo 终态后的当前版本号 @param effective 是否为修订生效，终止和驳回为 0
     * @param companyId 生效修订的法人组织 @param departmentId 生效修订的业务部门 @param staffId 生效修订的业务员
     * @param terminationDate 终态后的终止日期 @param terminationReason 终态后的终止原因
     * @return 影响行数
     */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE agr_agreement SET status = #{status}, pending_action = #{pendingAction}, approval_state = #{result},"
            + " approval_delivery_id = #{delivery}, current_revision_id = UUID_TO_BIN(#{currentRevision}),"
            + " working_revision_id = UUID_TO_BIN(#{workingRevision}), revision_no = #{revisionNo},"
            + " first_effective_at = CASE WHEN #{effective} = 1 THEN COALESCE(first_effective_at, CURRENT_TIMESTAMP(6))"
            + " ELSE first_effective_at END,"
            + " current_effective_at = CASE WHEN #{effective} = 1 THEN CURRENT_TIMESTAMP(6) ELSE current_effective_at END,"
            + " company_id = CASE WHEN #{effective} = 1 THEN UUID_TO_BIN(#{companyId}) ELSE company_id END,"
            + " department_id = CASE WHEN #{effective} = 1 THEN UUID_TO_BIN(#{departmentId}) ELSE department_id END,"
            + " staff_id = CASE WHEN #{effective} = 1 THEN UUID_TO_BIN(#{staffId}) ELSE staff_id END,"
            + " termination_date = #{terminationDate}, termination_reason = #{terminationReason},"
            + " version = version + 1, updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + AGREEMENT + FROZEN)
    int finishHead(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
            @Param("version") long version, @Param("instance") String instance,
            @Param("delivery") String delivery, @Param("result") String result,
            @Param("purpose") String purpose, @Param("status") String status,
            @Param("pendingAction") String pendingAction, @Param("currentRevision") String currentRevision,
            @Param("workingRevision") String workingRevision, @Param("revisionNo") int revisionNo,
            @Param("effective") int effective, @Param("companyId") String companyId,
            @Param("departmentId") String departmentId, @Param("staffId") String staffId,
            @Param("terminationDate") LocalDate terminationDate,
            @Param("terminationReason") String terminationReason);

    /** 同一事务登记审批轮次的终态和交付回执；复核轮次申请人与实例标识，已签发的轮次不再改动。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.agreement.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE agr_agreement_approval SET result = #{result}, delivery_id = #{delivery},"
            + " completed_at = CURRENT_TIMESTAMP(6), updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE" + TENANT + " AND agreement_id = UUID_TO_BIN(#{id}) AND round_no = #{round}"
            + " AND instance_id = #{instance} AND applicant_id = UUID_TO_BIN(#{actor}) AND result IS NULL")
    int finishApproval(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
            @Param("round") int round, @Param("instance") String instance, @Param("result") String result,
            @Param("delivery") String delivery);
}
