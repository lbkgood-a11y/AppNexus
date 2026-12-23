# supply-chain-service

供应链业务域聚合工程。本目录只做 Maven 聚合，不放置代码；每个子目录是一个独立的业务上下文。

## 子域约定

| 子域 | 目录 / artifactId | 根包 | 职责边界 | 状态 |
|---|---|---|---|---|
| 协议 | `agreement` / `supply-chain-agreement` | `com.appnexus.supplychain.agreement` | 采购、销售合同及框架协议的订立、条款、生效、变更、终止与履约额度；其他子域经其 `api` 引用协议 | 已建并接入 |
| 项目 | `project` / `supply-chain-project` | `com.appnexus.supplychain.project` | 业务立项、以销定购/以购定销（含统购分销）双侧规划明细、修订与审批（`prj_` 表前缀）；下游合同经其 `api` 引用项目 | 阶段 1 建设中 |
| 采购 | `procurement` / `supply-chain-procurement` | `com.appnexus.supplychain.procurement` | 请购、采购订单、供应商协同 | 未建 |
| 销售 | `sales` / `supply-chain-sales` | `com.appnexus.supplychain.sales` | 销售订单及合同执行 | 未建 |
| 发货 | `shipping` / `supply-chain-shipping` | `com.appnexus.supplychain.shipping` | 发货计划与发货指令；实物出库执行经仓储子域公开契约完成 | 未建 |
| 仓储 | `warehousing` / `supply-chain-warehousing` | `com.appnexus.supplychain.warehousing` | 入库、出库、库存等仓储作业 | 未建 |

表中职责为规划边界，子域建立时以其设计文档为准。

## 约束

- 命名与归属执行 [模块归属与命名规范](../../../docs/development/模块归属与命名规范.md)；分层执行 [后端标准工程结构与 AI 生成约束](../../../docs/development/后端标准工程结构与AI生成约束.md)。
- 子域内职责包为 `api`、`application`、`domain`、`adapter`、`bootstrap`，每个包提供中文 `package-info.java`。
- 子域间只经对方 `api` 公开契约协作，禁止互读表、共享内部实现；聚合层不放公共代码。
- 与 `bulk-warehousing-service`（大宗仓储）互不关联：不互相依赖，不共享代码、表、对象/操作标识及权限编码。
- 表名以子域名为前缀（如 `warehousing_`、`procurement_`），避免与 bulk 现有无前缀表（如 `inbound_notice`）冲突。
- 主数据（商品、业务伙伴、仓库）只经 `master-data-service` 公开契约引用；权限统一接入平台权限模型。
- 子域须先在本表及规范第 2 节登记业务范围再建工程；建立时不预建空 Java 包，包、`package-info.java`、`monolith-app` 装配与架构测试随首个真实用例一并交付。
