---
name: appnexus-new-feature
description: >-
  Guides end-to-end development of a new module, business object, CRUD workspace,
  or full-stack feature in the AppNexus repository while maximizing reuse of
  existing UI, business components, and backend public ports. Use this skill
  whenever the user asks to create a new module, add a new business object,
  build a new management/document page, or develop a new feature in AppNexus.
---

# AppNexus 新模块 / 新功能共驾开发流程

本 Skill 将 AppNexus 的“规格卡对齐 → 可复用资产检索 → 脚手架生成 → 前后端范式与编码约束 → 一键体检与真机验收”固化为标准三阶段执行流。详细条款不在此重复，直接以仓库权威文档为准。

## 必读规范指针（按需读取，不重复抄写正文）

- **开工与复用**：[新功能开发快速上手指南](../../../docs/development/新功能开发快速上手指南.md)（全栈单据照抄 `SupplyAgreement`，后端树形主档照抄 `AccountingGroup`，禁止复制历史混层代码）、[新功能需求规格卡与 AI 协作模板](../../../docs/development/新功能需求规格卡与AI协作模板.md)、[可复用资产索引](../../../docs/development/可复用资产索引.md)（**编码前必读**）
- **后端架构与编码规范**：[后端标准工程结构与 AI 生成约束](../../../docs/development/后端标准工程结构与AI生成约束.md)、[模块归属与命名规范](../../../docs/development/模块归属与命名规范.md)、[架构与分包边界](../../../docs/development/架构与分包边界.md)、[后端类型命名与分包规范](../../../docs/development/后端类型命名与分包规范.md)
- **业务对象、API 与异常契约**：[业务对象完整声明规范](../../../docs/development/业务对象完整声明规范.md)、[业务对象数据权限声明标准](../../../docs/development/业务对象数据权限声明标准.md)、[业务服务统一开发规范](../../../docs/development/业务服务统一开发规范.md)、[API 命名与生命周期管理规范](../../../docs/development/API命名与生命周期管理规范.md)、[全局统一异常处理方案](../../../docs/development/全局统一异常处理方案.md)
- **前端 UI 与交互规范**：[前端 UI 与代码生成规范](../../../docs/development/前端UI与代码生成规范.md)

---

## 阶段 A：需求规格对齐与资产复用（先不出大规模业务代码）

1. **补齐规格卡缺项**：若用户描述不完整，用简洁提问补齐以下关键业务事实（不要猜测业务规则）：
   - 归属服务/模块、业务对象编码（UpperCamelCase）与类型（`MASTER_DATA` / `TRANSACTION`）、表名及菜单/API 路径；
   - 核心业务字段（类型精度、必填、创建后可改、关联主数据/字典、校验规则）；
   - 操作编码与权限边界（行范围 `ALL`/`RULES`、脱敏/只读字段）、状态流转与租户唯一性；
   - 是否接入编码发号、工作流审批、打印、定时任务，以及**本期明确不做**的范围。
2. **强制检索可复用资产**：先读取 [可复用资产索引](../../../docs/development/可复用资产索引.md)，在方案中明确列出：
   - 直接复用的前端 UI/模板（`BusinessWorkspace`、`ManagementTable`、`ManagedDialog`、`RecordAuditDetails`、`AppPagination`、`InfoHint`、`FloatingError`、`LoadErrorResult` 等）；
   - 直接复用的业务组件（如 `CodingInput`、`AttachmentUpload`、`GeographyPicker`、`AccountingGroupSelect`、`PrintPreview`）与统一 HTTP 底座（`http.mutate()`、`formatErrorWithFieldLabels`）；
   - 直接复用的后端公开端口；若确需新建通用组件，写明现有资产不适用的具体原因。
3. **输出落位与执行方案并等待确认**：
   - 模块落位及建议执行的 [scaffold-business-object.mjs](../../../scripts/scaffold-business-object.mjs) 命令参数（先 `--dry-run` 确认）；
   - 建表草图（单列 `id`、`tenant_id`、四审计列与中文注释）、`*.fields.xml` 物理列/路由映射、D01–D12 声明要点、API 路径、错误码与双语词条规划。
   - **必须暂停并等待用户确认方案后，再进入阶段 B 编码。**

---

## 阶段 B：脚手架生成与前后端合规编码

用户确认方案后执行：

1. **优先脚手架生成骨架**：新增业务对象优先运行 `node scripts/scaffold-business-object.mjs`（先 `--dry-run` 核对文件清单），避免漏掉 `package-info.java`、`*.fields.xml`、四审计列或宿主薄壳。
2. **后端架构与编码范式检查点**：
   - **建表与迁移**：每张新建自有表（主表、明细、关联、日志）均须含单列 `id`、适用 `tenant_id`、`created_by`/`created_at`/`updated_by`/`updated_at`（`BINARY(16)` / `TIMESTAMP(6)` UTC）及中文列注释，列表索引以 `tenant_id` 为前缀；
   - **六边形分包与依赖**：按 `api` / `application` / `domain` / `adapter/(web|persistence|integration)` / `bootstrap` 落位；`domain` 层保持纯业务规则，**零 Spring / MyBatis / SQL 依赖**；Controller 仅做入参校验与委派，**禁止直接注入 Mapper 或手写角色/权限判断**；
   - **包文档与类型命名**：每个自有 Java 源码包与测试包维护中文 `package-info.java`；Controller、UseCase、Service、Repository、Mapper、Po 按 [后端类型命名与分包规范](../../../docs/development/后端类型命名与分包规范.md) 命名；
   - **统一权限与对象声明**：对象、操作、行权限与字段路由集中在唯一 `BusinessObjects.Provider` + `ObjectFieldRoutes.Provider` + 非空 `*.fields.xml`；写事务固定顺序：**先 `gate.authorize(...)` → 再锁行与校验乐观锁 `version` → 再落库更新**；
   - **API 与异常契约**：遵循第一方 `/api/` 命名规范；错误响应统一走全局 ProblemDetail 与受控错误码，不泄露内部堆栈或敏感值；高精度金额/数量按契约以字符串或 `BigDecimal` 传输避免前端浮点丢精；
   - **测试补齐**：补齐领域/应用单元测试与关键集成测试（覆盖正向闭环、越权 403、跨租户隔离、非法状态/字段校验）。
3. **前端架构、UI 与编码范式检查点**：
   - **模块边界**：领域组件放 `frontend/modules/<domain>/src/`，**严禁导入 `@/`**；宿主 `frontend/apps/admin/src/views/` 仅保留薄壳路由并透传 `$attrs`；
   - **全局布局继承（13.1.1）**：凡含 `v-if` / `v-else` 多根视图的组件声明 `defineOptions({ inheritAttrs: false })` 并在各互斥根节点绑定 `v-bind="$attrs"`；
   - **UI 风格与复用**：严格沿用 `vue-pure-admin` 与 Element Plus 主题变量，**禁止硬编码独立主题色**，兼容浅色/深色主题与移动端；图标统一走 `@appnexus/icons` 语义入口；只读审计展示统一复用 `RecordAuditDetails`；
   - **HTTP、错误处理与国际化**：宿主 API 写操作统一使用 `@/utils/http` 的 `http.mutate()`（禁止手写 `/bff/csrf`），字段级错误反馈复用 `formatErrorWithFieldLabels` / `FloatingError` / `LoadErrorResult`；全部 UI 文案对称写入 `zh-CN.yaml` 与 `en.yaml` 并使用 `useI18n()` 的 `t(...)`。
4. **代码与系统配置注释自检**：
   - 公开类型、接口、关键方法及安全/权限/租户/幂等/并发约束按对应语言规范编写中文 Javadoc / TSDoc / SQL / YAML 注释，重要参数写明含义、单位、取值范围与默认行为；
   - 新增或修改系统配置（含环境变量、端口、超时、CI 工作流）必须附相邻中文注释（用途、单位、默认值/必填、生效条件），严禁出现密码、Token、私钥等明文敏感值。
5. **同步派生目录**：若新增错误码或新增可复用公开组件/后端公开接口，运行：
   - `node scripts/generate-error-catalog.mjs`
   - `node scripts/generate-asset-catalog.mjs`

---

## 阶段 C：一键体检、真实页面验收与交付留证

1. **执行本地一键体检**：
   - 常规全量：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-local.ps1 -Mode Full`
   - 涉及新建表或 Flyway 迁移时追加 `-WithDb`，验证真实数据库迁移与 `GlobalRecordAuditTest`。
2. **真实运行态验证**（仅静态构建通过不得宣称交付完成）：
   - 正向闭环：新建 → 刷新确认真实落库 → 编辑保存 → 状态流转 → 非法输入给出清晰字段错误提示；
   - 主题与全局布局（13.1.1 规范）：中英切换、深色模式、390px 窄屏无横向滚动条、确认 `main-content` 边距/圆角计算样式继承；
   - 反向安全：无权限账号按钮隐藏且直调接口返回 403，跨租户数据不可见。
3. **交付留证与收口**：
   - 按 [功能交付门禁要求](../../../docs/development/功能交付门禁要求.md) 逐项核对 G01–G09、C01–C10 与 D01–D12，将实际验证命令、结果与未验证项如实写入 `docs/validation/`；
   - 汇总 `git status -s` 与变更清单，等待用户确认后再执行提交或推送。

---

## 严禁红线（与 `scripts/check-ai-guardrails.mjs` 对齐）

- 禁止修改或删除已提交的历史 Flyway 迁移脚本（`V*__*.sql`）；
- 禁止为骗过门禁而扩张基线或例外清单（`access-build-baseline.txt`、`access-build-reviewed.tsv`、`operation-ui-exclusions.json`）；
- 禁止新增 `@Disabled`、`it.skip`、`describe.skip`、`test.skip` 或使用 `-DskipTests` 宣称通过；
- 禁止在业务/页面 `.vue` 中新增裸 `<el-dialog>`、`<el-drawer>`、`<el-table>` 或硬编码 `locale.value.startsWith("zh")`；
- 禁止在前端引入 Mock 假数据、浏览器 Token 存储或硬编码角色权限判断。
