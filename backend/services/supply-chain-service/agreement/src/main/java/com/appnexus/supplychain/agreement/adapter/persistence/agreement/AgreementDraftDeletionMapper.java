package com.appnexus.supplychain.agreement.adapter.persistence.agreement;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.authorization.RowAccessControl.Predicate;
import java.util.Map;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 草稿删除写语句全部绑定同一协议和同一租户的事务许可；子表始终按协议所属修订锁定。 */
@Mapper
@PlatformScoped(tables = {"agr_agreement", "agr_agreement_revision", "agr_agreement_line", "agr_agreement_settlement", "agr_agreement_term", "agr_agreement_approval"})
public interface AgreementDraftDeletionMapper {
    String TENANT = " tenant_id = UUID_TO_BIN(#{tenant}) ";
    String OWNER = " AND agreement_id = UUID_TO_BIN(#{id}) ";
    String CHILD = " AND revision_id IN (SELECT id FROM agr_agreement_revision WHERE " + TENANT + OWNER + ")";
    String ROOT = " AND id = UUID_TO_BIN(#{id}) AND version = #{version} AND status = 'DRAFT' "
            + "AND current_revision_id IS NULL AND (approval_state IS NULL OR approval_state <> 'SUBMITTED')";

    /** @param tenant 可信租户 @param id 协议 UUID @param access 删除计划谓词 @return 持锁状态记录 */
    @GuardedScope(tenant = "tenant", predicate = "access", resource = "supplychain.agreement", actions = "delete")
    @Select({"SELECT ", AgreementQueryMapper.HEAD, AgreementQueryMapper.ROOT,
            AgreementQueryMapper.TENANT, AgreementQueryMapper.AGREEMENT, " /*appnexus-bind:access*/ ", "FOR UPDATE"})
    Map<String, Object> lock(@Param("tenant") String tenant, @Param("id") String id, @Param("access") Predicate access);

    /** 清解除草稿到修订的外键。版本和草稿状态在 SQL 中守护写入。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "delete")
    @Update("UPDATE agr_agreement SET working_revision_id = NULL WHERE " + TENANT + ROOT)
    int unlink(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version);

    /** 只删除已经持锁的协议的审批轮次。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "delete")
    @Delete("DELETE FROM agr_agreement_approval WHERE " + TENANT + OWNER)
    int approvals(@Param("tenant") String tenant, @Param("id") String id);

    /** 只删除已经持锁的协议的商品行。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "delete")
    @Delete("DELETE FROM agr_agreement_line WHERE " + TENANT + CHILD)
    int lines(@Param("tenant") String tenant, @Param("id") String id);

    /** 只删除已经持锁的协议的结算行。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "delete")
    @Delete("DELETE FROM agr_agreement_settlement WHERE " + TENANT + CHILD)
    int settlements(@Param("tenant") String tenant, @Param("id") String id);

    /** 只删除已经持锁的协议的条款行。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "delete")
    @Delete("DELETE FROM agr_agreement_term WHERE " + TENANT + CHILD)
    int terms(@Param("tenant") String tenant, @Param("id") String id);

    /** 从属记录和协议头指针清理后移除内容修订。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "delete")
    @Delete("DELETE FROM agr_agreement_revision WHERE " + TENANT + OWNER)
    int revisions(@Param("tenant") String tenant, @Param("id") String id);

    /** 最后移除同一受控草稿头。 */
    @GuardedScope(tenant = "tenant", recordId = "id", resource = "supplychain.agreement", actions = "delete")
    @Delete("DELETE FROM agr_agreement WHERE " + TENANT + ROOT)
    int head(@Param("tenant") String tenant, @Param("id") String id, @Param("version") long version);
}
