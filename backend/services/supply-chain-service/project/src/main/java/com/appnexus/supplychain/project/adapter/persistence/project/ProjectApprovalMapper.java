package com.appnexus.supplychain.project.adapter.persistence.project;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import java.time.LocalDate;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 业务项目审批冻结读取与终态回写 SQL 映射（系统审批桥接专属）。
 * 终态回写按系统执行语义写入 {@code updated_by = NULL} 并校验实例、申请人、版本与幂等投递标识。
 */
@Mapper
@PlatformScoped(tables = {"prj_project", "prj_project_revision", "prj_project_approval"})
public interface ProjectApprovalMapper {
    String AUTHORITY = "system.supplychain.project.approval";

    /** 读取审批冻结记录及治理修订摘要。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.approval", serviceKeys = {"id"}, serviceRead = true)
    @Select("""
            <script>
            SELECT p.id AS rawId, BIN_TO_UUID(p.id) id, p.project_no projectNo, p.project_kind projectKind,
                p.trade_type tradeType, p.status, p.pending_action pendingAction,
                p.approval_state approvalState, p.approval_round approvalRound,
                p.approval_instance_id approvalInstanceId, p.approval_delivery_id approvalDeliveryId,
                BIN_TO_UUID(p.approval_applicant_id) approvalApplicantId,
                p.revision_no revisionNo, p.version,
                BIN_TO_UUID(p.current_revision_id) currentRevisionId,
                BIN_TO_UUID(p.working_revision_id) workingRevisionId,
                p.termination_date terminationDate, p.termination_reason terminationReason,
                r.currency, r.effective_date effectiveDate, r.expiry_date expiryDate,
                r.purchase_amount purchaseAmount, r.sales_amount salesAmount,
                r.change_reason changeReason, r.trade_type revisionTradeType,
                BIN_TO_UUID(r.company_id) revisionCompanyId,
                BIN_TO_UUID(r.department_id) revisionDepartmentId,
                BIN_TO_UUID(r.staff_id) revisionStaffId,
                (SELECT ap.basis_version FROM prj_project_approval ap
                 WHERE ap.tenant_id = p.tenant_id AND ap.project_id = p.id
                   AND ap.round_no = p.approval_round LIMIT 1) approvalBasisVersion,
                UTC_TIMESTAMP(6) databaseNow
            FROM prj_project p
            LEFT JOIN prj_project_revision r ON r.tenant_id = p.tenant_id AND r.project_id = p.id
              AND r.id = COALESCE(p.working_revision_id, p.current_revision_id)
            WHERE p.tenant_id = UUID_TO_BIN(#{tenant}) AND p.id = UUID_TO_BIN(#{id})
            <if test="lock">FOR UPDATE OF p</if>
            </script>
            """)
    Map<String, Object> approval(@Param("tenant") String tenant, @Param("id") String id,
                                 @Param("lock") boolean lock);

    /** 变更生效前封存旧生效修订。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE prj_project_revision SET revision_status = 'SUPERSEDED',"
            + " updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})"
            + " AND id = UUID_TO_BIN(#{revision}) AND revision_status = 'EFFECTIVE'"
            + " AND EXISTS (SELECT 1 FROM prj_project h WHERE h.tenant_id = UUID_TO_BIN(#{tenant})"
            + " AND h.id = UUID_TO_BIN(#{id}) AND h.approval_applicant_id = UUID_TO_BIN(#{actor})"
            + " AND h.approval_state = 'SUBMITTED')")
    int supersede(@Param("tenant") String tenant, @Param("id") String id,
                  @Param("actor") String actor, @Param("revision") String revision);

    /** 将审批通过的工作修订置为生效态并分配版本号。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE prj_project_revision SET revision_status = 'EFFECTIVE', revision_no = #{revisionNo},"
            + " approved_at = CURRENT_TIMESTAMP(6), effective_at = CURRENT_TIMESTAMP(6),"
            + " updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})"
            + " AND id = UUID_TO_BIN(#{revision}) AND revision_status = 'SUBMITTED'")
    int effectRevision(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
                       @Param("revision") String revision, @Param("revisionNo") int revisionNo);

    /** 驳回或撤回时将工作修订退回草稿态供继续编辑。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE prj_project_revision SET revision_status = 'DRAFT',"
            + " updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})"
            + " AND id = UUID_TO_BIN(#{revision}) AND revision_status = 'SUBMITTED'")
    int rejectRevision(@Param("tenant") String tenant, @Param("id") String id,
                       @Param("actor") String actor, @Param("revision") String revision);

    /** 终态原子更新项目头（system 语义 updated_by = NULL，严格匹配版本/实例/申请人/待审态/空交付键）。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.approval", serviceKeys = {"id", "actor"})
    @Update("""
            <script>
            UPDATE prj_project SET
                approval_state = #{result}, approval_delivery_id = #{deliveryId},
                status = #{status}, pending_action = #{pendingAction},
                current_revision_id = <if test="currentRev != null">UUID_TO_BIN(#{currentRev})</if><if test="currentRev == null">NULL</if>,
                working_revision_id = <if test="workingRev != null">UUID_TO_BIN(#{workingRev})</if><if test="workingRev == null">NULL</if>,
                revision_no = #{revisionNo},
                <if test="effective == 1">
                  first_effective_at = COALESCE(first_effective_at, CURRENT_TIMESTAMP(6)),
                  current_effective_at = CURRENT_TIMESTAMP(6),
                  company_id = UUID_TO_BIN(#{company}),
                  department_id = UUID_TO_BIN(#{department}),
                  staff_id = UUID_TO_BIN(#{staff}),
                  trade_type = #{tradeType},
                </if>
                termination_date = #{terminationDate},
                termination_reason = #{terminationReason},
                version = version + 1, updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)
            WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND id = UUID_TO_BIN(#{id})
              AND version = #{basisVersion} AND approval_instance_id = #{instanceId}
              AND approval_applicant_id = UUID_TO_BIN(#{actor})
              AND approval_state = 'SUBMITTED' AND approval_delivery_id IS NULL
            </script>
            """)
    int finishHead(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
                   @Param("basisVersion") long basisVersion, @Param("instanceId") String instanceId,
                   @Param("deliveryId") String deliveryId, @Param("result") String result,
                   @Param("status") String status, @Param("pendingAction") String pendingAction,
                   @Param("currentRev") String currentRev, @Param("workingRev") String workingRev,
                   @Param("revisionNo") int revisionNo, @Param("effective") int effective,
                   @Param("company") String company, @Param("department") String department,
                   @Param("staff") String staff, @Param("tradeType") String tradeType,
                   @Param("terminationDate") LocalDate terminationDate,
                   @Param("terminationReason") String terminationReason);

    /** 终态回写审批轮次表。 */
    @GuardedScope(tenant = "tenant", serviceOperation = "system.supplychain.project.approval", serviceKeys = {"id", "actor"})
    @Update("UPDATE prj_project_approval SET result = #{result}, delivery_id = #{deliveryId},"
            + " completed_at = CURRENT_TIMESTAMP(6), updated_by = NULL, updated_at = CURRENT_TIMESTAMP(6)"
            + " WHERE tenant_id = UUID_TO_BIN(#{tenant}) AND project_id = UUID_TO_BIN(#{id})"
            + " AND round_no = #{round} AND instance_id = #{instanceId} AND delivery_id IS NULL")
    int finishApproval(@Param("tenant") String tenant, @Param("id") String id, @Param("actor") String actor,
                       @Param("round") int round, @Param("instanceId") String instanceId,
                       @Param("result") String result, @Param("deliveryId") String deliveryId);
}
