# 新功能需求规格卡与 AI 协作模板

> **适用模式：初级工程师（人） + AI 结对开发**
>
> 团队共享工作区 Skill 已同步沉淀至 [.agents/skills/appnexus-new-feature/SKILL.md](../../.agents/skills/appnexus-new-feature/SKILL.md)（拉取代码后自动生效）；若所用 AI 工具未启用工作区 Skill，直接复制下方规格卡与两段式提示词即可。
> 本模板把人的精力从“背规范”聚焦到 **① 把业务事实说清 ② 盯死 AI 防作弊红线 ③ 亲自验收真实页面**，其余机械结构交给官方样板、脚手架与一键体检脚本。

---

## 一、开工前必填：1 页业务需求规格卡（人先填完，再发给 AI）

```markdown
### 1. 基本归属
- 功能名称：
- 对象类型：[ ] 主档（MASTER_DATA） / [ ] 事务单据（TRANSACTION）
- 所属服务与模块：（如 master-data-service / supply-chain-service/agreement）
- 业务对象编码（UpperCamelCase）：（如 PurchaseRequisition）
- 表名（遵守模块前缀）：（如 pr_purchase_requisition）
- 菜单路由与 API 基路径：（如 /supply-chain/purchase-requisitions -> /api/supply-chain/purchase-requisitions）

### 2. 业务字段清单（不含系统默认 id / tenant_id / version / 四审计列）
| 字段英文名 | 中文名 | 类型与长度/精度 | 必填 | 创建后可改 | 字典/关联主数据 | 备注/业务规则 |
|---|---|---|---|---|---|---|
| code | 单据编号 | VARCHAR(64) | 是 | 否 | 编码规则可选 | 租户内唯一 |
| name | 名称 | VARCHAR(200) | 是 | 是 | 无 | |

### 3. 操作与权限边界
| 操作编码 | 中文名称 | 谁能操作（角色/管理域） | 行范围（ALL/RULES） | 字段保护（隐藏/脱敏/只读） |
|---|---|---|---|---|
| list | 查询 | 租户业务成员 | ALL / RULES | 无 |
| create | 新增 | 租户业务成员 | ALL / RULES | 无 |
| update | 修改 | 租户业务成员 | ALL / RULES | 无 |
| setStatus / submit | 启停 / 提交 | 租户业务成员 | ALL / RULES | 无 |

### 4. 状态流转与唯一性约束
- 初始状态：
- 允许的状态转换（含触发条件与失败拒绝条件）：
- 租户内唯一键组合：

### 5. 通用能力勾选
- [ ] 编码规则发号（CodingField）
- [ ] 工作流审批（Workflow，需注明触发操作与审批摘要字段）
- [ ] 业务打印（Print）
- [ ] 定时任务（Scheduled Task）

### 6. 页面交互模板与拟复用资产（先查 [可复用资产索引](可复用资产索引.md) 再勾选）
- 布局模板（四选一）：
  - [ ] 标准列表（`BusinessWorkspace` + `ManagementTable`）
  - [ ] 左树右表（`TreeListTemplate`，默认 220px / 收起 48px）
  - [ ] 树形表格
  - [ ] 列表 + 详情/编辑页签（`TabbedDetailTemplate`，系统审计置底）
- 拟复用的现有组件 / 公开端口（必填，禁止重复造轮子）：
  - 前端 UI / 业务组件：（如 `ManagedDialog`、`CodingInput`、`AccountingGroupSelect`、`AttachmentUpload`、`http.mutate()`）
  - 后端公开端口：（如 `MasterDataReferenceNames`、`AgreementReferences`、`RowAccessControl`）
  - 如确需新建组件，说明现有资产不适用的原因：

### 7. 本期明确不做
- （明确写出排除项，防止 AI 过度设计或改动无关模块）
```

---

## 二、标准两段式 AI 协作提示词（直接复制使用）

### 阶段 A：先对齐方案与脚手架（不直接大改代码）
```text
请严格遵循仓库根目录 AGENTS.md 与 docs/development/新功能开发快速上手指南.md，
参照唯一官方样板（全栈单据参考 SupplyAgreement，后端树形主档参考 AccountingGroup），
禁止复制历史混层代码。

以下是已确认的业务需求规格卡：
<粘贴上面的规格卡>

请先不要大规模写代码，先输出：
1. 对照 docs/development/可复用资产索引.md 确认本次可直接复用的前端组件、业务组件与后端公开端口；
2. 建议执行的 scripts/scaffold-business-object.mjs 命令参数（或复用既有模块的落位）；
3. 新增/修改的文件清单、数据库表结构（含单列 id、tenant_id、四审计列中文注释）与 *.fields.xml 字段/路由映射；
4. 业务对象声明（D01–D12）及需要新增的错误码与双语词条规划。
等我确认后再开始编码。
```

### 阶段 B：实现与一键自检
```text
方案确认，请开始实现，并严格遵守：
1. 前端写操作统一使用 @/utils/http 的 http.mutate()，禁止手写 /bff/csrf；
2. 前端领域模块放 frontend/modules/<domain>/，禁止导入 @/ 宿主路径，多根组件必须 inheritAttrs: false + v-bind="$attrs"；
3. 严禁修改历史 Flyway 迁移、严禁扩大门禁基线/例外清单、严禁使用 @Disabled / .skip 跳过测试；
4. 实现完成后运行 `powershell -ExecutionPolicy Bypass -File scripts/verify-local.ps1 -Mode Full` 与真实页面验证，并把结果如实写入 docs/validation/。
```

---

## 三、初级工程师合入前必查：5 条 AI 防作弊红线 + 5 分钟真机验收

### 5 条红线（`scripts/check-ai-guardrails.mjs` 会自动检查，人工提交前再看 `git diff --stat` 复核）
1. **未私改门禁基线**：`scripts/access-build-baseline.txt`、`scripts/access-build-reviewed.tsv`、`frontend/scripts/operation-ui-exclusions.json` 不得为骗绿灯而扩张；
2. **未删弱/跳过测试**：不允许出现新增 `@Disabled`、`it.skip`、`describe.skip` 或 `-DskipTests` 宣称通过；
3. **未篡改历史 Flyway**：已提交的旧 `Vxxx__*.sql` 不可修改或删除；
4. **未在前端造假或绕权**：无 Mock 假成功、无浏览器 Token 存储、无前端硬编码角色判断；
5. **未越界改无关文件**：`git diff --stat` 中所有改动文件均与本次需求直接相关。

### 5 分钟真实页面点击验收清单（不可跳过）
1. **正向闭环（有权限账号）**：打开页面 → 新建一条记录 → 刷新浏览器确认数据真实落库 → 编辑保存 → 触发一条非法输入确认错误提示清晰友好；
2. **外观与适配**：切换英文、深色模式、窄屏（390px 宽），确认无原始 i18n 键、无横向滚动条、外边距与邻近页面一致；
3. **反向权限（无权限账号或跨租户）**：确认无权限按钮不显示，且浏览器控制台/接口直调返回 403，看不到其他租户数据。

---

## 四、分级 Review 规则

| 变更级别 | 适用场景 | 放行条件 |
|---|---|---|
| **常规放行（轻量 Review）** | 标准主档/单据增删改查、常规字段扩展、前端交互与国际化、单测补齐 | `verify-local.ps1` 全绿 + 5 条防作弊红线通过 + 5 分钟真机验收 + `docs/validation/` 留证 |
| **强制资深/架构师 Review** | 权限/安全/拦截器改动、公共组件或跨模块契约变更、资金/库存/并发锁核心事务、存量表结构与数据迁移 | 除上述全部条件外，必须由资深工程师逐行审查设计、SQL 计划与回滚方案 |
