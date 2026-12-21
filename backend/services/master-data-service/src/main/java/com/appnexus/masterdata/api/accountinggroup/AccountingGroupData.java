package com.appnexus.masterdata.api.accountinggroup;

import java.time.Instant;
import java.util.List;

/** 核算组公开数据契约；只承载序列化后的视图与写入命令，禁止包含平台审计原样可写字段。 */
public final class AccountingGroupData {
    private AccountingGroupData() {}

    /**
     * 核算组关联的适用部门视图。
     *
     * @param departmentId 部门组织单元 UUID
     * @param departmentCode 部门编码
     * @param departmentName 部门名称
     * @param departmentEnabled 部门当前是否启用
     * @param isDefault 是否为该部门的默认核算组
     */
    public record DepartmentLink(String departmentId, String departmentCode, String departmentName,
                                 boolean departmentEnabled, boolean isDefault) {}

    /**
     * 核算组档案只读视图（用于列表、懒加载树节点、详情及写入返回）。
     *
     * @param id 核算组 UUID
     * @param parentId 上级核算组 UUID；根节点或上级不可见时仍保留 ID，配合 parentVisible 标记断层
     * @param depth 层级深度，1..6
     * @param code 租户内唯一编码
     * @param name 核算组名称
     * @param organizationId 所属组织 UUID（数据权限维度）
     * @param organizationName 所属组织名称
     * @param remarks 备注
     * @param enabled 是否启用
     * @param version 乐观锁版本
     * @param path 从可见根到当前节点的全路径名称
     * @param leaf 是否叶子节点（按当前授权可见子节点判断）
     * @param hasChildren 是否有可见下级节点（用于树形懒加载展开指示）
     * @param parentVisible 若存在 parentId，其上级是否在当前授权范围内可见
     * @param departments 当前授权范围内可见的适用部门列表
     */
    public record GroupView(String id, String parentId, int depth, String code, String name,
                            String organizationId, String organizationName, String remarks,
                            boolean enabled, long version, String path, boolean leaf,
                            boolean hasChildren, boolean parentVisible,
                            List<DepartmentLink> departments) {}

    /**
     * 核算组列表分页响应。
     *
     * @param rows 当前页记录
     * @param total 同一权限与筛选条件下的总数
     * @param page 页码，从 1 开始
     * @param size 每页条数
     */
    public record Page(List<GroupView> rows, long total, int page, int size) {}

    /**
     * 新建核算组请求。
     *
     * @param parentId 上级核算组 UUID，空表示根节点
     * @param code 唯一编码，1..64 ASCII 字母数字及 . _ -
     * @param name 核算组名称，1..200 字符
     * @param organizationId 所属启用组织 UUID
     * @param remarks 备注，最多 500 字符
     */
    public record CreateInput(String parentId, String code, String name, String organizationId, String remarks) {}

    /**
     * 修改/移动核算组请求；移动通过修改 parentId 并同步重算子树深度实现。
     *
     * @param parentId 新上级核算组 UUID，空表示移至根节点
     * @param name 核算组名称，1..200 字符
     * @param organizationId 所属启用组织 UUID
     * @param remarks 备注，最多 500 字符
     * @param version 当前乐观锁版本，必填
     */
    public record UpdateInput(String parentId, String name, String organizationId, String remarks, Long version) {}

    /**
     * 移动核算组上级节点请求。
     *
     * @param parentId 目标上级核算组 UUID，空表示移动为根节点
     * @param version 当前乐观锁版本，必填
     */
    public record MoveInput(String parentId, Long version) {}

    /**
     * 所属组织下拉候选项。
     *
     * @param id 组织单元 UUID
     * @param code 组织编码
     * @param name 组织名称
     * @param parentId 上级组织 UUID
     * @param enabled 是否启用
     */
    public record OrganizationOption(String id, String code, String name, String parentId, boolean enabled) {}

    /**
     * 启停核算组请求。
     *
     * @param enabled 目标启用状态
     * @param version 当前乐观锁版本，必填
     */
    public record StatusInput(Boolean enabled, Long version) {}

    /**
     * 单个部门关联配置项。
     *
     * @param departmentId 部门组织单元 UUID
     * @param isDefault 是否设为该部门默认核算组
     */
    public record DepartmentAssignmentInput(String departmentId, Boolean isDefault) {}

    /**
     * 维护核算组适用部门集合请求（覆盖当前操作者组织权限范围内的关联集合）。
     *
     * @param departments 目标部门列表
     * @param version 核算组当前乐观锁版本，必填
     */
    public record AssignDepartmentsInput(List<DepartmentAssignmentInput> departments, Long version) {}

    /**
     * 下游单据选择器候选核算组。
     *
     * @param id 核算组 UUID
     * @param code 编码
     * @param name 名称
     * @param organizationId 所属组织 UUID
     * @param organizationName 所属组织名称
     * @param parentId 上级核算组 UUID
     * @param path 全路径名称
     * @param leaf 是否叶子节点
     * @param version 当前乐观锁版本
     * @param departmentLinked 是否关联当前传入部门
     * @param departmentDefault 是否为当前部门默认核算组
     */
    public record SelectableOption(String id, String code, String name, String organizationId,
                                   String organizationName, String parentId, String path, boolean leaf, long version,
                                   boolean departmentLinked, boolean departmentDefault) {}

    /**
     * 核算组候选分页结果。
     *
     * @param rows 当前页候选
     * @param total 符合权限与部门筛选条件的总数
     * @param page 当前页码
     * @param size 每页条数
     */
    public record SelectablePage(List<SelectableOption> rows, long total, int page, int size) {}

    /**
     * 启停历史单条展示快照（与公共 StatusHistory 对齐，便于强类型序列化）。
     *
     * @param version 目标版本
     * @param beforeEnabled 变更前状态
     * @param afterEnabled 变更后状态
     * @param createdBy 操作账号 UUID
     * @param createdAt UTC 操作时间
     */
    public record HistoryItem(long version, boolean beforeEnabled, boolean afterEnabled,
                              String createdBy, Instant createdAt) {}
}
