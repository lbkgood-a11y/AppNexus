package com.appnexus.masterdata.api.accountinggroup;

import com.appnexus.masterdata.api.accountinggroup.AccountingGroupData.*;
import com.appnexus.masterdata.api.masterdata.StatusHistory;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.util.List;

/**
 * 核算组主数据管理公开输入端口；沿用可信租户上下文、功能权限、行数据范围及乐观锁约束。
 */
public interface AccountingGroupManagement {
    String OBJECT = "AccountingGroup";
    String RESOURCE = "masterdata.accountinggroup";

    /**
     * 查询核算组；支持按上级懒加载或按关键字搜索命中节点及可见祖先。
     *
     * @param context 可信租户和成员
     * @param parentId 可选父核算组 UUID；传入空字符串或特定标记仅查根节点，未传 keyword 且未传 parentId 时按分页查询
     * @param rootOnly 是否仅查询根节点（parent_id IS NULL）
     * @param keyword 可选编码或名称关键字
     * @param enabled 可选启用状态过滤
     * @param page 页码，从 1 开始
     * @param size 每页条数，1..200
     * @return 授权范围内的核算组分页
     */
    Page list(VerifiedTenantContext context, String parentId, boolean rootOnly,
              String keyword, Boolean enabled, int page, int size);

    /**
     * 读取单个核算组详情及可见适用部门。
     *
     * @param context 可信租户和成员
     * @param id 核算组 UUID
     * @return 授权范围内的核算组详情
     */
    GroupView read(VerifiedTenantContext context, String id);

    /**
     * 新建核算组。
     *
     * @param context 可信租户和成员
     * @param input 创建请求
     * @return 创建后的核算组记录
     */
    GroupView create(VerifiedTenantContext context, CreateInput input);

    /**
     * 修改核算组名称、所属组织、备注或移动上级节点。
     *
     * @param context 可信租户和成员
     * @param id 核算组 UUID
     * @param input 更新请求
     * @return 更新后的核算组记录
     */
    GroupView update(VerifiedTenantContext context, String id, UpdateInput input);

    /**
     * 移动核算组至新上级节点（重算自身与子树深度，保留名称、所属组织与备注）。
     *
     * @param context 可信租户和成员
     * @param id 核算组 UUID
     * @param input 目标上级节点及当前版本
     * @return 更新后的核算组记录
     */
    GroupView move(VerifiedTenantContext context, String id, MoveInput input);

    /**
     * 查询当前授权范围内可用作核算组所属组织的启用组织列表。
     *
     * @param context 可信租户和成员
     * @param action 目标动作（create 或 update），用于按该动作的组织数据范围收窄候选
     * @return 可用组织列表
     */
    List<OrganizationOption> organizationOptions(VerifiedTenantContext context, String action);

    /**
     * 启用或停用核算组，并追加启停历史。
     *
     * @param context 可信租户和成员
     * @param id 核算组 UUID
     * @param input 目标状态与当前版本
     * @return 状态更新后的核算组记录
     */
    GroupView setStatus(VerifiedTenantContext context, String id, StatusInput input);

    /**
     * 查询某核算组下当前操作者有组织读取权限的适用部门集合。
     *
     * @param context 可信租户和成员
     * @param id 核算组 UUID
     * @return 可见的适用部门列表
     */
    List<DepartmentLink> listDepartments(VerifiedTenantContext context, String id);

    /**
     * 维护核算组在当前操作者组织范围内可见的适用部门集合（保留范围外既有关联，提交范围外部门时拒绝）。
     *
     * @param context 可信租户和成员
     * @param id 核算组 UUID
     * @param input 目标部门关系及当前版本
     * @return 更新后的核算组记录
     */
    GroupView assignDepartments(VerifiedTenantContext context, String id, AssignDepartmentsInput input);

    /**
     * 查询核算组启停历史。
     *
     * @param context 可信租户和成员
     * @param id 核算组 UUID
     * @param page 页码，从 1 开始
     * @param size 每页条数
     * @return 启停历史分页
     */
    StatusHistory.Page readStatusHistory(VerifiedTenantContext context, String id, int page, int size);

    /**
     * 查询单据选择器可用核算组（仅返回启用且有读取权限、若传 departmentId 则已关联该部门的项，默认项置顶）。
     *
     * @param context 可信租户和成员
     * @param keyword 关键字
     * @param departmentId 可选部门 UUID
     * @param page 页码
     * @param size 每页条数
     * @return 候选分页
     */
    SelectablePage selectablePage(VerifiedTenantContext context, String keyword, String departmentId, int page, int size);
}
