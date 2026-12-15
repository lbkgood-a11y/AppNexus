package com.appnexus.supplychain.agreement.application.agreement;

import com.appnexus.platform.authorization.AccessPlan;
import com.appnexus.supplychain.agreement.api.agreement.ReadAgreementsUseCase.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 协议查询输出端口，适配器必须使用可信计划约束 SQL 并执行商务字段投影。 */
public interface AgreementQueries {
    /** @param plan 本次查询的权威访问计划 @param filter 已校验的业务条件 @return 一致的列表与总数 */
    Page list(AccessPlan plan, Filter filter);
    /** @param plan 本次查询的权威访问计划 @param id 协议标识 @return 可见的详情，缺失或越权时拒绝 */
    Detail detail(AccessPlan plan, UUID id);
    /** @param plan 本次查询的权威访问计划 @param id 协议标识 @return 受控版本摘要 */
    List<Map<String, Object>> revisions(AccessPlan plan, UUID id);
    /** @param plan 本次查询的权威访问计划 @param id 协议标识 @param revisionNo 带归属检查的版本号 @return 受控版本 */
    Revision revision(AccessPlan plan, UUID id, int revisionNo);
    /** @param plan 本次查询的权威访问计划 @param id 协议标识 @return 受控审批历史 */
    List<Map<String, Object>> approvals(AccessPlan plan, UUID id);
}
