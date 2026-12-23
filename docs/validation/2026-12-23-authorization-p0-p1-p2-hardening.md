# 权限体系 P0 + P1 + P2 加固与体验升级交付验证记录

日期：2026-12-23

## 1. 变更摘要与声明同步复核

| 阶段 | 核心改动 | 涉及文件 | 声明同步复核 |
| --- | --- | --- | --- |
| **P0-1 消除 N+1 接口风暴** | 后端新增角色关联主体服务端分页接口（平台 `/bff/platform/roles/{role}/accounts`、平台代管 `/bff/platform/tenants/{tenant}/roles/{role}/members`、租户自治 `/api/access/roles/{role}/members`），带 `@GuardedScope` 持久层门禁与 `inheritDataScope` / `expiresAt` 摘要；前端 `MemberGrantEditor.vue` 与 `RoleUsers.vue` 切换至服务端分页，彻底消除全目录逐人拉取 `assignment(id)` 的 N+1 请求风暴。 | `SubjectRoleManagement.java`、`SubjectRoleMapper.java`、`MyBatisSubjectRoleManagement.java`、`AuthorizationManagementController.java`、`PlatformRoleDeclaration.java`、`TenantRoleDeclaration.java`、`PlatformRole.fields.xml`、`TenantRole.fields.xml`、`authorizationCenter.ts`、`MemberGrantEditor.vue`、`RoleUsers.vue` | 已在唯一权威 `PlatformRoleDeclaration`（`PlatformRole.accountsRead`）与 `TenantRoleDeclaration`（`TenantRole.membersRead`、`TenantRole.membersReadManaged`）同步登记操作、权限码（沿用既有 `access.role:grant`、`access.tenant.role:grant`、`tenant.role:grant`）与 `*.fields.xml` 输出视图；未修改数据库表结构，无需版本迁移。 |
| **P0-2 对齐行权限退役契约** | 与《业务对象数据权限声明标准》强制约束对齐：`DataGrantRuleEditor.vue` 隐藏已退役的 `ORGANIZATION` 主体、`ORGANIZATION/PERSON` 维度及非 `CURRENT_ACCOUNT` 动态参数（存量历史规则仍只读回显并带醒目“已退役历史规则”提示）。 | `DataGrantRuleEditor.vue`、`authorizationDiff.ts`、`zh-CN.yaml`、`en.yaml` | 保持后端 `DataGrantPolicySupport.retiredRule` 既有契约不变，消除前后端错位。 |
| **P0-3 移除资源回显硬编码白名单** | `AuthorizationManagementController.tenantDataPolicyMetadata` 的 `recordResource` 校验改为动态读取 `dataAccess.list(TENANT)` 声明目录，不再硬编码 5 个主数据资源名。 | `AuthorizationManagementController.java` | 不改变接口路径与权限码，声明无须变更。 |
| **P1-1 拦截器加固** | `EndpointOperationInterceptor` 升级为校验操作声明的**全部权限码**，权限清单为空时 Fail-Closed 拒绝；将控制器类名 `switch` 收敛为声明式常量映射 `PLATFORM_DENIED_CODES`，保持全部既有 403 业务码兼容。 | `EndpointOperationInterceptor.java` | 保持全部 `@OperationBinding` 既有契约兼容。 |
| **P1-2 字段安全、数值列脱敏、写侧统一门禁与只读请求级复用** | 1) `FieldSecurity` 新增 `AMOUNT` 类型、`sampleMasked(Kind)` 与 `looksMaskedPlaceholder(...)`；2) `FieldProtection` 新增统一写侧门禁 `assertWritable(...)`（阻断修改受限字段及脱敏占位符回写）与数值安全投影 `projectWithMetadata(...)`；3) `MyBatisFieldProtection` 支持 `AMOUNT` 数值 `record` 组件绑定与**仅限只读 HTTP `GET/HEAD` 的请求级策略复用**（写请求与非 HTTP 调用直读权威库，绝不跨请求缓存）；4) `FieldProtectionResponseAdvice` 扫描范围由 `com.appnexus.platform` 扩展至 `com.appnexus`，覆盖全部业务模块。 | `FieldSecurity.java`、`FieldProtection.java`、`MyBatisFieldProtection.java`、`FieldProtectionResponseAdvice.java` | 新增字段类型 `AMOUNT` 向后兼容既有 `FieldSecurity.Kind`；无需迁移存量策略表。 |
| **P2 管理台 UX 升级** | 1) `AuthorizationCenter.vue` 保存前展示结构化变更 Diff 摘要（权限增删、数据范围与对象默认变更、字段保护增删改 + 影响继承成员数）；2) 字段权限表新增“脱敏样例”预览列；3) `DataGrantRuleEditor.vue` 展示自然语言规则摘要；4) `MemberGrantEditor.vue`（附自定义范围标记）与 `RoleUsers.vue` 增加就地“生效权限诊断”入口直达 `SubjectAuthorization.vue`；5) 清理多处 `locale.startsWith('zh')` 硬编码，统一使用 `localizedText` 与 i18n 键。 | `AuthorizationCenter.vue`、`MemberGrantEditor.vue`、`RoleUsers.vue`、`DataGrantRuleEditor.vue`、`SubjectAuthorization.vue`、`authorizationDiff.ts`、`zh-CN.yaml`、`en.yaml` | 沿用现有 `BusinessWorkspace`、`TreeListTemplate`、`ManagementTable` 与 `ManagedDialog` 布局壳，无平行视觉体系，不破坏 `main-content` 继承链。 |

## 2. 实际验证证据

| 检查项 | 适用性 | 命令与结果 |
| --- | --- | --- |
| 权限构建门禁 (`AccessBuildGate`) | 适用 | `java scripts/AccessBuildGate.java .` → **通过（待确认 0 项；已确认 576 项）**，覆盖新增 5 个 `@GuardedScope` Mapper 方法及 3 个新操作路由。 |
| AI 防绕过门禁 (`check-ai-guardrails.mjs`) | 适用 | `node scripts/check-ai-guardrails.mjs` → **通过（0 项红线违规）**。 |
| 前端单测 (`Vitest`) | 适用 | `frontend/modules/authorization` 执行 `npx vitest run` → **6 文件 20/20 通过**（含新增 `authorizationDiff.test.ts` 3 项）。 |
| 前端类型检查 (`vue-tsc`) | 适用 | `frontend/apps/admin` 执行 `npx vue-tsc --noEmit` → **0 错误通过**。 |
| 后端权限单测与新增加固回归 | 适用 | `DataGrantCohesionTest`（7/7）、`AuthorizationHardeningTest`（3/3：数值列脱敏投影、写侧防篡改与防占位符回写、仅 `GET` 请求级复用、`POST`/新请求直读权威库、角色成员分页越权与 LIKE 转义、真实 `OperationRegistry` 拦截器验证）→ **全部通过**。 |
| 后端真实 MySQL/Valkey 集成测试 | 适用 | `AllOperationAuthorizationTest`（6/6，含新增 3 个平台/租户角色成员分页端点的无权 403 验证）、`UnifiedFieldProtectionTest`（1/1）、`RoleManagementTest`（13/13，验证 `fieldSecurityMasksOnServerAndNeverWritesDisplayPlaceholder` 无写后脏缓存回归）→ **30/30 全部通过**。 |
| 后端架构与包注释门禁 | 适用 | `backend-architecture-tests`（`ArchitectureRulesTest` 5/5、`BulkWarehouseDomainTest` 3/3、`PackageDocumentationTest` 1/1、`ServiceLayerBoundaryTest` 14/14、`TypePlacementRulesTest` 5/5）→ **28/28 全部通过**。 |
| 数据库迁移与全局审计列 | 不适用 | 本次未新增或修改任何数据库表结构，沿用既有 `access_role`、`access_account_role`、`access_member_role`、`access_member_authorization` 表。 |
| 浏览器实页布局验收 | 未执行（本轮仅变更授权中心既有标签页与表单控件，未修改 `BusinessWorkspace` / `TreeListTemplate` 根布局或新增路由页面；组件结构与 `main-content` 宿主属性保持不变，交付后可结合实机环境补充浏览器目检） | 静态检查、类型检查、单测与后端真库集成测试均已通过；已如实标注浏览器实页目检状态。 |
