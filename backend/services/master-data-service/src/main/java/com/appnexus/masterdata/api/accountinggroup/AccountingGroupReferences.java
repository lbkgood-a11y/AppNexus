package com.appnexus.masterdata.api.accountinggroup;

import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 供供应链协议等业务单据引用的核算组公开端口；
 * 所有调用均在当前可信租户及调用者读取权限范围内执行，不暴露未授权或已停用数据细节。
 */
public interface AccountingGroupReferences {
    /**
     * 核算组公开引用快照。
     *
     * @param id 核算组 UUID
     * @param code 核算组编码
     * @param name 核算组名称
     * @param organizationId 所属组织 UUID
     * @param parentId 上级核算组 UUID
     * @param path 从根到当前节点的全路径名称
     * @param leaf 是否叶子节点
     * @param version 当前版本号
     */
    record Reference(UUID id, String code, String name, UUID organizationId,
                     UUID parentId, String path, boolean leaf, long version) {}

    /**
     * 单据选择器候选项。
     *
     * @param accountingGroup 核算组基本信息
     * @param departmentLinked 是否关联当前部门
     * @param departmentDefault 是否为当前部门默认核算组
     */
    record Option(Reference accountingGroup, boolean departmentLinked, boolean departmentDefault) {}

    /**
     * 校验一组核算组 ID 对当前租户与操作者均启用、可见，且（若指定 departmentId）已关联该部门。
     * 跨租户、不存在、已停用、无权限或未关联部门均以统一错误拒绝，不泄漏记录存在性。
     *
     * @param context 可信租户与成员
     * @param ids 待校验的核算组 UUID 字符串集合
     * @param departmentId 当前业务部门 UUID（非空时同时校验部门适用关系）
     */
    void requireSelectable(VerifiedTenantContext context, Collection<String> ids, String departmentId);

    /**
     * 分页查询可用核算组候选项；传入部门时仅返回关联该部门且启用的核算组，默认项置前。
     *
     * @param context 可信租户与成员
     * @param keyword 编码或名称模糊过滤
     * @param departmentId 可选部门 UUID
     * @param page 页码，从 1 开始
     * @param size 每页条数
     * @return 可用核算组候选列表
     */
    List<Option> selectable(VerifiedTenantContext context, String keyword, String departmentId, int page, int size);

    /**
     * 查询指定部门当前启用的默认核算组；若未配置、部门不可用、核算组停用或不在授权范围内返回空。
     *
     * @param context 可信租户与成员
     * @param departmentId 业务部门 UUID
     * @return 默认核算组（可空）
     */
    Optional<Reference> defaultForDepartment(VerifiedTenantContext context, String departmentId);
}
