package com.appnexus.supplychain.project.application.project;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.project.api.project.ProjectReferences.Page;
import com.appnexus.supplychain.project.api.project.ProjectReferences.ReferenceQuery;
import com.appnexus.supplychain.project.api.project.ProjectReferences.Selection;
import java.util.UUID;

/** 已生效项目引用查询输出端口。 */
public interface ProjectReferenceQueries {
    /** @param plan 已规划的 reference 范围 @param query 筛选条件 @return 授权分页结果 */
    Page effective(AccessPlan plan, ReferenceQuery query);

    /**
     * @param plan 已规划的 reference 范围
     * @param projectId 目标项目 UUID
     * @param expectedRevisionNo 期望版本号
     * @param lineKey 可选稳定明细标识
     * @param query 与选择一致的条件
     * @return 复核通过的项目摘要与对应侧明细
     */
    Selection require(AccessPlan plan, UUID projectId, int expectedRevisionNo, UUID lineKey, ReferenceQuery query);
}
