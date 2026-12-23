package com.appnexus.supplychain.project.application.project;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Detail;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Filter;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Page;
import com.appnexus.supplychain.project.api.project.ReadTradeProjectsUseCase.Revision;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 项目管理读输出端口。 */
public interface ProjectQueries {
    /** @param plan 已规划的 list 范围 @param filter 分页及筛选 @return 授权分页结果 */
    Page list(AccessPlan plan, Filter filter);

    /** @param plan 已规划的 list 范围 @param id 项目 UUID @return 项目详情 */
    Detail detail(AccessPlan plan, UUID id);

    /** @param plan 已规划的 list 范围 @param id 项目 UUID @return 历史修订摘要 */
    List<Map<String, Object>> revisions(AccessPlan plan, UUID id);

    /** @param plan 已规划的 list 范围 @param id 项目 UUID @param revisionNo 生效版本号 @return 指定修订 */
    Revision revision(AccessPlan plan, UUID id, int revisionNo);

    /** @param plan 已规划的 list 范围 @param id 项目 UUID @return 审批轮次列表 */
    List<Map<String, Object>> approvals(AccessPlan plan, UUID id);
}
