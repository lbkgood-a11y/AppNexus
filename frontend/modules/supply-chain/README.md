# 供应链领域前端模块 (`@appnexus/supply-chain`)

本包承载供应链协议（采购协议、销售协议、三方协议）的领域界面、契约类型与状态展示辅助，与宿主应用 `@appnexus/admin` 通过明确的公开入口和接口注入解耦，不直接依赖宿主内部路径 `@/`。

## 组件复用与布局边界

- 复用 `vue-pure-admin` 应用壳及 `@appnexus/ui` 提供的 `BusinessWorkspace`、`ManagementTable`、`TabbedDetailTemplate`、`PageHeader`、`AppPagination`、`ManagedDialog`、`FloatingError`、`RecordAuditDetails` 与 `VxeTable`/`VxeColumn`。
- 协议编号生成复用 `@appnexus/business-object/coding-input` (`CodingInput`)；核算组选择复用 `@appnexus/master-data/accounting-group-select` (`AccountingGroupSelect`)。
- 列表、编辑草稿、详情三个互斥顶层视图均显式声明 `defineOptions({ inheritAttrs: false })` 并通过 `v-bind="$attrs"` 将宿主下发的 `main-content` 等布局属性透传至真实容器，遵循全局布局继承规范。
- 全部中文/英文界面文案集中定义于 `frontend/apps/admin/locales/zh-CN.yaml` 与 `en.yaml` 的 `supplyAgreement` 命名空间，模块内不硬编码双语字面量。
- 页面仅做展示与命令派发；行范围、字段保护、金额计算、版本并发控制及审批状态机全部由后端权威执行。

## 构建参数说明

| 参数 | 用途及默认/缺省行为 |
| --- | --- |
| `package.name` / `private` / `type` | 固定为 `@appnexus/supply-chain`；`private=true` 禁止发布；`type=module` 使用 ES 模块 |
| `exports` | 公开 `.`（类型与状态辅助）及 `./agreements`（协议工作台组件），禁止业务方深层导入 |
| `scripts.build` / `typecheck` | 运行 `vue-tsc --noEmit --skipLibCheck` 校验类型；生产产物由 `@appnexus/admin` Vite 统一打包 |
| `scripts.test` | 运行 Vitest 执行模块内单元测试 |
| `dependencies` | 复用仓库公共包 `@appnexus/ui`、`@appnexus/business-object` 与 `@appnexus/master-data` |
| `peerDependencies` | 由宿主提供唯一 `vue`、`vue-router`、`vue-i18n` 与 `element-plus` 实例，避免多实例冲突 |
| `tsconfig.compilerOptions` | `target=ES2022`、`module=ESNext`、`moduleResolution=Bundler`、`strict=true`、`lib=[ES2022, DOM]`，与仓库相邻领域模块保持一致 |
