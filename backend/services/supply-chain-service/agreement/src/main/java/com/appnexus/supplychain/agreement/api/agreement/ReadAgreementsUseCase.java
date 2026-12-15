package com.appnexus.supplychain.agreement.api.agreement;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 供应链协议受控查询入口，提供管理列表、详情、内容版本和审批历史。 */
public interface ReadAgreementsUseCase {
    String RESOURCE = "supplychain.agreement";
    String LIST_PERMISSION = RESOURCE + ":list";
    String PATH = "/api/supply-agreements";

    /** 协议列表条件。页码从 1 开始，页容量 1–200，类型为三个业务页面之一。 */
    record Filter(String agreementType, String status, String pendingAction, String keyword,
                  UUID counterpartyId, UUID companyId, LocalDate effectiveFrom, LocalDate effectiveTo,
                  int page, int pageSize, String sort) {
        /** @return 数据库分页偏移，使用长整型避免大页码溢出 */
        public long offset() {
            return ((long) page - 1) * pageSize;
        }
    }

    /** 同租户、同过滤条件和同授权范围下返回的数据及总数。 */
    record Page(List<Map<String, Object>> rows, long total) {}

    /** 协议内容快照，所有子记录属于同一个已经授权的修订。 */
    record Revision(Map<String, Object> header, List<Map<String, Object>> lines,
                    List<Map<String, Object>> settlements, List<Map<String, Object>> terms) {}

    /** 当前概要及有权查看的生效版、工作版；缺少对应版本时为空。 */
    record Detail(Map<String, Object> header, Revision current, Revision working) {}

    /** @param context 安全边界验证的租户成员 @param filter 有界分页及业务条件 @return 已授权协议及总数 */
    Page list(VerifiedTenantContext context, Filter filter);

    /** @param context 安全边界验证的租户成员 @param id 协议标识 @return 已授权的数据快照 */
    Detail detail(VerifiedTenantContext context, UUID id);

    /** @param context 安全边界验证的租户成员 @param id 协议标识 @return 可见的生效及封存修订摘要 */
    List<Map<String, Object>> revisions(VerifiedTenantContext context, UUID id);

    /** @param context 安全边界验证的租户成员 @param id 协议标识 @param revisionNo 正整数版本号 @return 可见的指定修订快照 */
    Revision revision(VerifiedTenantContext context, UUID id, int revisionNo);

    /** @param context 安全边界验证的租户成员 @param id 协议标识 @return 当前可见协议的审批历史 */
    List<Map<String, Object>> approvals(VerifiedTenantContext context, UUID id);
}
