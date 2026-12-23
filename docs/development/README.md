# 开发规范统一入口

本目录是全仓开发约束的唯一权威入口，由根目录 [AGENTS.md](../../AGENTS.md) 强制引用，人工开发与 AI 生成代码同等适用。

---

## 一、快速开工（日常开发与新成员必读）

> **不要从历史代码里随机复制模板**，按以下唯一样板与上手指南开工：

- **第一步**：查阅自动生成的 [可复用资产索引](可复用资产索引.md)（前端 UI、业务组件、统一 HTTP 与后端公开接口）与 [新功能开发快速上手指南（Golden Path）](新功能开发快速上手指南.md)。
- **人 + AI 协作模板与团队 Skill**：开发前先填写 [新功能需求规格卡与 AI 协作模板](新功能需求规格卡与AI协作模板.md)，并按其中的 5 条防作弊红线与 5 分钟真机验收清单把关；支持工作区 Skill 的 AI 助手会自动加载团队共享 Skill [.agents/skills/appnexus-new-feature/SKILL.md](../../.agents/skills/appnexus-new-feature/SKILL.md) 按三阶段流程推进。
- **唯一官方样板**：
  - **全栈事务单据**：`SupplyAgreement`（`backend/services/supply-chain-service/agreement` + `frontend/modules/supply-chain`）
  - **全栈树形主档**：`AccountingGroup`（`backend/services/master-data-service/.../accountinggroup` + `frontend/modules/master-data/src/accounting-group`）

---

## 二、按主题域检索权威规范（16 份）

### 1. 后端工程与架构边界
| 规范 | 适用范围 |
|---|---|
| [后端标准工程结构与 AI 生成约束](后端标准工程结构与AI生成约束.md) | 目录归属、依赖矩阵、事务装配、请求线程与租户持久化、AI 执行流程 |
| [架构与分包边界](架构与分包边界.md) | 业务上下文所有权、公开边界、跨模块协作与扩包决策 |
| [模块归属与命名规范](模块归属与命名规范.md) | 新增或重命名目录、Maven 模块、Java 包与表前缀归属 |
| [后端类型命名与分包规范](后端类型命名与分包规范.md) | Controller、UseCase、Service、Repository、Mapper、Po 命名与职责落位 |

### 2. 业务对象、权限与通用能力
| 规范 | 适用范围 |
|---|---|
| [业务对象完整声明规范](业务对象完整声明规范.md) | 唯一 `BusinessObjects.Provider`、D01–D12、三层准入边界、非空 `fieldModel()` / `*.fields.xml` 与变更同步复核 |
| [业务对象数据权限声明标准](业务对象数据权限声明标准.md) | 行范围（ALL/RULES）、动态参数、自动响应字段保护、对象通用能力执行与受控 CRUD |
| [业务服务统一开发规范](业务服务统一开发规范.md) | 统一权限模型强制接入、表主键与租户归属、全局四审计列、引用名称解析与主数据启停历史 |
| [通用能力完整声明规范](通用能力完整声明规范.md) | CAP01–CAP12 及现有 `WORKFLOW` / `PRINT` / `CODING` 驱动接入边界 |
| [定时任务开发标准](定时任务开发标准.md) | 定时任务目录、执行目标与租户计划接入 |
| [字典编码与业务值标准](字典编码与业务值标准.md) | 平台/租户业务字典编码与值规范 |
| [API 命名与生命周期管理规范](API命名与生命周期管理规范.md) | 第一方 `/api/`、平台 `/bff/platform/`、外部 `/v1/` 接口命名与 OpenAPI 契约检查 |
| [全局统一异常处理方案](全局统一异常处理方案.md) | ProblemDetail 错误契约、在线错误文案、`http.mutate` 与前端浮层反馈 |

### 3. 前端 UI 与代码生成
| 规范 | 适用范围 |
|---|---|
| [前端 UI 与代码生成规范](前端UI与代码生成规范.md) | vue-pure-admin 基线、组件复用、左树 220px/48px、客商详情基线、主题国际化及 13.1.1 全局布局继承验收 |

### 4. 交付门禁与技术基线
| 规范 | 适用范围 |
|---|---|
| [功能交付门禁要求](功能交付门禁要求.md) | 开发前检查、G01–G09 必审清单、C01–C10 触发门禁、`docs/validation/` 留证模板 |
| [技术版本与许可证基线](技术版本与许可证基线.md) | 仓库权威 Java/Spring Boot/Node/pnpm/MySQL/Valkey 版本来源与许可证边界 |
| [新功能开发快速上手指南](新功能开发快速上手指南.md) | 新手 5 步落点、官方样板、一键脚手架与体检命令、高频门禁报错速查 |
| [可复用资产索引](可复用资产索引.md) | 由 `scripts/generate-asset-catalog.mjs` 自动生成的全部可复用前端 UI/业务组件、HTTP 底座与后端公开接口清单 |
| [新功能需求规格卡与 AI 协作模板](新功能需求规格卡与AI协作模板.md) | 1 页业务需求规格卡、两段式 AI 提示词、5 条防绕过红线与分级 Review 规则 |

---

## 三、维护原则

- **唯一真相源**：注释与系统配置规范唯一维护在 [AGENTS.md](../../AGENTS.md)，各专题条款唯一维护在对应专题正文，不在本入口重复摘抄。
- **同步演进**：新增或修改开发约束时同步更新受影响规范、本入口及关联门禁脚本；删除被替代的正文，不保留已移除模块或未实现能力的过时描述。
- **证据优先**：测试与静态门禁（`AccessBuildGate`、`check-operation-bindings.mjs`、`check-locales.mjs`、`generate-error-catalog.mjs --check`、`audit-data-access.mjs`）仅证明其实际覆盖范围，尚未自动检查的项仍须按 [功能交付门禁要求](功能交付门禁要求.md) 人工留证。
