# 供应链领域 DDD 划分与架构设计蓝图

日期：2026-12-23。状态：架构规划基线（`agreement` 已建；`project`、`contract`（含物流合同）、`settlement` 已确认；其余上下文按演进路线立项实施）。

遵守规范：[开发规范统一入口](../../development/README.md)、[架构与分包边界](../../development/架构与分包边界.md)、[模块归属与命名规范](../../development/模块归属与命名规范.md)、[后端标准工程结构与 AI 生成约束](../../development/后端标准工程结构与AI生成约束.md)、[业务对象完整声明规范](../../development/业务对象完整声明规范.md) 及 [业务服务统一开发规范](../../development/业务服务统一开发规范.md)。

---

## 1. 战略设计原则与子域分类

本架构遵循 **DDD 战略设计 + 六边形依赖原则**，以**统一业务语言、核心不变量、事务一致性边界与数据所有权**划分限界上下文，当前阶段统一装配在 `monolith-app` 模块化单体中（**逻辑子域与 Maven 模块不等同于独立部署微服务**）。

| 子域类型 | 判定标准 | 对应上下文 |
|---|---|---|
| **核心域（Core Domain）** | 决定企业供应链竞争力的核心交易与履约规则 | `agreement`（协议）、`project`（项目）、`order`（交易订单与报价）、`contract`（采/销/物流合同）、`shipping`（发运与国际货运）、`warehousing`（仓储作业与签收）、`inventory`（库存核算与规则） |
| **支撑子域（Supporting Subdomain）** | 保障交易闭环、风控合规与业财核算的必要业务能力 | `quota`（统一额度）、`trace`（供应链关系）、`customs`（口岸关务）、`machining`（流通/委外加工）、`settlement`（合同结算单）、`fee`（费用与分摊）、`invoice`（发票税务）、`ledger`（往来台账）、`payment`（资金支付与融资）、`costing`（成本收入与凭证标识）、`reporting`（只读报表与看板） |
| **通用子域（Generic Subdomain）** | 跨业务域共享的平台底座与主数据能力 | `platform-service`（身份、租户、权限、编码、工作流、打印、导入导出、在线监控）、`master-data-service`（客商、商品、计量单位、仓库、组织树、岗位人员、核算组） |
| **独立隔离上下文** | 与本供应链域无业务耦合的并行服务 | `bulk-warehousing-service`（大宗仓储，与 `supply-chain-service` 互不依赖、不共享代码/表/权限码，仅共同引用主数据） |

---

## 2. 完整供应链 DDD 领域划分图

### 2.1 全景领域划分图（限界上下文地图）

![供应链域 DDD 限界上下文划分全景图](供应链领域划分图.svg)

### 2.2 结构化上下文分层图（Mermaid）

```mermaid
flowchart TB
  subgraph L5["L5 只读分析层（不拥有写入表）"]
    RPT["reporting 报表与经营看板（跨上下文穿透查询 / 综合报表）"]
  end

  subgraph L4["L4 业财结算与资金域"]
    SET["supply-chain/settlement（settlement_）| 支撑 · 已确认独立子域：合同结算单、总览复核、费用税差、计息违约、贴息返息、出仓与收付款明细"]
    FEE["finance/fee（fee_）| 支撑：费用类型配置、费用单与分摊策略"]
    INVC["finance/invoice（inv_）| 支撑：进销项发票、物理发票、税控开票、货票对应、收入成本使用明细"]
    ARAP["finance/ledger（ledger_）| 支撑：往来类型与核算配置、应收应付/实收付台账、冲抵核销、余额与日结任务、逾期风控"]
    PAY["finance/payment（pay_）| 支撑：付款申请/银行/票据明细、收付款登记、实付记录、承兑票据、信用证"]
    COST["finance/costing（cost_）| 支撑：成本定义/核销、成本单/调整、收入配置/收入单/调整、凭证标识"]
  end

  subgraph L3["L3 履约执行与实物域（supply-chain-service）"]
    SHIP["shipping（shipping_）| 核心：到/发货通知、到单进程、提单、第三方/其他发货、订舱单与柜型、装柜清单、在途登记与物流"]
    WH["warehousing（warehousing_）| 核心：出入仓通知（含退货）、仓库回单与联系人、回单调整、出仓子表、客户签收"]
    INV["inventory（inventory_）| 核心：库存余额、时点库存、复核日志、库存标签、调拨、盘点、分拆、预拣配规则、可售清单与分配结果"]
    CUS["customs（customs_）| 支撑：出口报关单、报关明细、报关商品明细"]
    MFG["machining（machining_）| 支撑：加工计划、加工通知、领料计划与汇总、加工工序、工序完工单"]
  end

  subgraph L2["L2 交易签约域（supply-chain-service）"]
    ORD["order（order_）| 核心：报价组成与确认、交易订单、配送/保险/开票/付款/其他费用"]
    CON["contract（con_）| 核心 · 已设计确认：采购合同（国内/国外/委托进口、关税消费税、代理费）、销售合同（收货人）、物流运输合同（路线/船舶/计费/投保）、结算计划与条款、交付计划"]
    TRC["trace（trace_）| 支撑：供应链上下游关系图谱与追溯"]
  end

  subgraph L1["L1 事前规划与风控域（supply-chain-service）"]
    AGR["agreement（agr_）| 核心 · 已建：采购/销售/三方框架协议、结算方式、条款模板"]
    PRJ["project（prj_）| 核心 · 已设计：以销定购/以购定销/统购分销项目、父子项目、采销规划明细、明暗佣与 FOB/CIF 预估"]
    QUO["quota（quota_）| 支撑：统一额度中心（额度定义、余额、预占用、正式占用、客户信用申请）"]
  end

  subgraph L0["L0 平台支撑与主数据底座（通用域）"]
    PLAT["platform-service：身份认证 / 租户 / 统一权限 / 编码 / 工作流 / 打印 / 导入导出 / 在线监控"]
    MD["master-data-service：客商 / 商品 / 计量单位 / 仓库 / 组织树 / 岗位人员 / 核算组"]
    BULK["bulk-warehousing-service（大宗仓储独立上下文，与供应链域互不依赖）"]
  end

  L4 --> L3
  L4 --> L2
  L4 --> L0
  L3 --> L2
  L3 --> L0
  L2 --> L1
  L2 --> L0
  L1 --> L0
  RPT -.-> L4
  RPT -.-> L3
  RPT -.-> L2
  RPT -.-> L1
```

### 2.3 端到端业务流转图

> 注：下图表达**业务单据与数据流转顺序**。其中 `machining` 与 `inventory`、`payment` 与 `ledger` 的双向反馈代表领域事件或应用编排回写（如加工领料/完工入库、付款冲销往来），**编译期 Maven 依赖严格单向无环**。

```mermaid
flowchart LR
  MD["主数据与组织"] --> AGR["agreement 协议"]
  MD --> PRJ["project 项目"]
  MD --> QUO["quota 统一额度"]
  AGR --> CON["contract 采/销/物流合同"]
  PRJ --> CON
  PRJ --> ORD["order 报价与订单"]
  QUO --> ORD
  QUO --> CON
  ORD --> CON
  CON --> TRC["trace 供应链关系"]
  CON --> SHIP["shipping 到发货/订舱/提单/在途"]
  CON --> CUS["customs 报关单"]
  SHIP --> WH["warehousing 出入仓/回单/签收"]
  WH --> INV["inventory 库存/调拨/盘点/拣配"]
  INV --> MFG["machining 加工与领料完工"]
  MFG --> INV
  CON --> SET["settlement 合同结算单"]
  WH --> SET
  SHIP --> FEE["fee 费用与分摊"]
  CON --> FEE
  FEE --> SET
  WH --> INVC["invoice 进销项发票/货票"]
  CON --> INVC
  CUS --> INVC
  SET --> ARAP["ledger 往来应收应付/冲抵/逾期"]
  INVC --> ARAP
  ARAP --> PAY["payment 付款/实付/承兑/信用证"]
  PAY --> ARAP
  PAY --> SET
  INVC --> COST["costing 成本/收入/凭证标识"]
  WH --> COST
  FEE --> COST
  COST --> RPT["reporting 报表与看板"]
  SET --> RPT
  ARAP --> RPT
  INV --> RPT
```

---

## 3. 全量限界上下文与核心聚合清单

| 层级 | 工程 / 子域 | 表前缀 | 子域类型 | 核心聚合 / 对象 | 当前状态 |
|---|---|---|---|---|---|
| L0 | `platform-service` | 平台既有 | 通用 | 身份、租户、权限、编码、工作流、打印、通用导入导出、在线监控 | ✅ 既有 |
| L0 | `master-data-service` | 主数据既有 | 通用 | 客商、商品、单位、仓库、组织树、岗位人员、核算组 | ✅ 既有 |
| L1 | `supply-chain-service/agreement` | `agr_` | 核心 | `SupplyAgreement`（采购/销售/三方框架协议）、条款模板 | ✅ 已建 |
| L1 | `supply-chain-service/project` | `prj_` | 核心 | `TradeProject`（以销定购/以购定销/统购分销、采销规划明细） | 📋 已设计 |
| L1 | `supply-chain-service/quota` | `quota_` | 支撑 | `QuotaAccount`（统一额度定义、余额、预占/占用、客户信用申请） | 规划 |
| L2 | `supply-chain-service/order` | `order_` | 核心 | `PriceQuote`（报价组成与确认）、`TradeOrder`（交易订单） | 规划 |
| L2 | `supply-chain-service/contract` | `con_` | 核心 | `PurchaseContract`、`SalesContract`、`LogisticsContract`、交付计划 | 📋 已设计确认 |
| L2 | `supply-chain-service/trace` | `trace_` | 支撑 | `SupplyChainLink`（供应链上下游关系与明细追溯） | 规划 |
| L3 | `supply-chain-service/shipping` | `shipping_` | 核心 | 到/发货通知、到单进程、提单、第三方发货、订舱单、装柜清单、在途登记 | 规划 |
| L3 | `supply-chain-service/warehousing` | `warehousing_` | 核心 | 出入仓通知（含退货）、仓库回单、回单调整、客户签收 | 规划 |
| L3 | `supply-chain-service/inventory` | `inventory_` | 核心 | 库存余额、时点库存、复核日志、调拨、盘点、分拆、拣配规则、可售与分配 | 规划 |
| L3 | `supply-chain-service/customs` | `customs_` | 支撑 | `CustomsDeclaration`（报关单、报关明细、商品明细） | 规划 |
| L3 | `supply-chain-service/machining` | `machining_` | 支撑 | 加工计划、加工通知、领料计划、加工工序、工序完工单 | 规划 |
| L4 | `supply-chain-service/settlement` | `settlement_` | 支撑 | `ContractSettlement`（结算单头、明细、总览、费用、计息、贴息、出仓、收付款） | 📋 归属已确认 |
| L4 | `finance-service/fee` | `fee_` | 支撑 | `FeeConfig`、`FeeOrder`、`FeeAllocation`（费用分摊策略与明细） | 规划 |
| L4 | `finance-service/invoice` | `inv_` | 支撑 | `PurchaseInvoice`、`SalesInvoice`、`TaxControlRecord`、`GoodsInvoiceMatch` | 规划 |
| L4 | `finance-service/ledger` | `ledger_` | 支撑 | 往来配置、应收应付/实收付往来单、核销关系、余额与日结任务、冲抵单、逾期风控 | 规划 |
| L4 | `finance-service/payment` | `pay_` | 支撑 | 付款申请与实付记录、收付款登记、承兑单与票据、信用证（`LetterOfCredit`） | 规划 |
| L4 | `finance-service/costing` | `cost_` | 支撑 | 成本定义/单/聚合/调整、收入配置/单/调整、业务凭证标识 | 规划 |
| L5 | `reporting`（读模型） | 无写入表 | 支撑 | 跨上下文综合报表、穿透查询视图、经营看板 | 规划 |

---

## 4. 上下文映射关系（Context Map 契约规范）

| 上游（U） | 下游（D） | 映射模式 | 协作约定 |
|---|---|---|---|
| `master-data-service` / `platform-service` | 全业务域 | OHS / PL（开放主机服务 + 发布语言） | 统一经公开 `api` 及 `ReferenceNames` 批量解析名称；禁止直读主数据/平台表 |
| `agreement` / `project` | `contract` / `order` | Customer / Supplier（客户-供应商） | 下游通过 `AgreementReferences` / `ProjectReferences` 复核引用版本与状态，只保存结构化引用键 |
| `quota` | `order` / `contract` / `shipping` | OHS（统一额度契约） | 统一提供 `reserve`（预占）→ `commit`（占用）→ `release`（释放），禁止业务域自建平行额度表 |
| `contract`（`purchase`/`sales`/`logistics`） | `shipping` / `customs` / `settlement` / `invoice` / `fee` | Customer / Supplier + PL | 经 `contract.api` 提供已生效合同与稳定行标识 `line_key` 复核；下游不反向改写合同正文 |
| `shipping` | `warehousing` / `fee` | Customer / Supplier + Domain Event | 发运/到货触发出入仓作业与物流费用归集；提单归属 `shipping` |
| `warehousing` | `inventory` / `settlement` / `invoice` / `costing` | Domain Event（事务 Outbox） | 回单/签收后发布领域事件驱动库存增减、结算取数、货票对应及成本收入确认 |
| `machining` | `inventory` | Domain Event / `api` | 领料扣减与完工入库通过标准库存命令/事件协作，避免双向强耦合 |
| `settlement` / `invoice` / `payment` | `ledger` | Domain Event / `api` | 结算确认、开票与实收付统一过账至往来台账并驱动冲抵与逾期计算 |
| 各业务域 | `reporting` | Read Model（CQRS 读投影） | 仅只读消费授权查询接口或投影视图，不拥有业务写入表，禁止业务核心反向依赖报表 |

---

## 5. 架构质量红线与治理原则

1. **严禁上帝模块与混层编排**：严禁再构建横跨十余个领域的超级 BFF 模块；严禁把发运、仓储、库存、加工混入单一模块；严禁把资金支付、往来台账、票据、信用证与检索/动态 SQL 引擎混入同一模块。
2. **严禁跨上下文直读物理表与传递依赖**：Maven 依赖必须显式声明且严格无环；跨上下文只能经对方公开 `api` 或可靠事件协作，由 `ArchitectureRulesTest` 门禁强校验。
3. **统一修订模型与稳定行标识**：交易与规划单据（协议、项目、合同、结算等）统一采用“身份头表 + 不可变/工作修订表 + 稳定 `line_key`”模式，严禁原地互换主键做版本备份。
4. **统一服务端计算与校验**：金额、税额、汇率折算、双单位换算、运保费分摊、代理费、关税/消费税均由纯 JDK 领域层计算，忽略客户端传入的计算结果；税率/比例统一 6 位小数（`DECIMAL(10,6)`，`HALF_UP`）。
5. **统一对象声明、权限与审计**：每个业务对象唯一实现 `BusinessObjects.Provider` + `ObjectFieldRoutes.Provider` + 非空 `*.fields.xml`；自有表统一单列 `id BINARY(16)` 主键、`tenant_id`、四个 UTC 审计字段与中文注释；写操作先 `ScopedWriteGate.authorize(...)` 再锁行与乐观锁校验。
6. **禁止弱语义反模式**：禁止使用 Java 类名多态软关联、无语义扩展列（`extend1~N`）、数字状态码、硬编码币种/业务 ID、中文字符串条件分支以及将 Mapper/DTO 放入 `entity` 包。

---

## 6. 待确认的工程归属事项与演进路线

### 6.1 后续批次工程落点确认

1. **`finance-service` 工程归属**：建议新建与 `supply-chain-service` 平级的 `backend/services/finance-service` 聚合（承接 `fee`、`invoice`、`ledger`、`payment`、`costing`）；`settlement` 按已确认决定保留在 `supply-chain-service/settlement`（仍装配于 `monolith-app`）。
2. **`supply-chain-service/quota` 统一额度中心**：以维度类型统一承接信用额度、合同额度、敞口额度等全部额度控制场景。
3. **`supply-chain-service/machining` 与 `supply-chain-service/order`**：按独立子域登记建设，保持与 `inventory`/`warehousing`/`contract` 清晰解耦。

### 6.2 推荐演进路线

| 阶段 | 交付子域 | 依赖前置 | 状态 |
|---|---|---|---|
| 阶段 0 | `supply-chain-service/agreement`（协议） | 平台底座、主数据、法人组织本币、核算组 | ✅ 已建 |
| 阶段 1 | `supply-chain-service/project`（项目，5 表） | 阶段 0 底座 | 📋 已设计 |
| 阶段 2 | `supply-chain-service/contract`（采/销/物流合同，20 表） | 阶段 0 + 阶段 1 | 📋 已设计确认 |
| 阶段 3 | `supply-chain-service/settlement`（结算单，10 表） | 阶段 2 | 📋 归属确认 |
| 阶段 4 | `supply-chain-service/{shipping,warehousing,inventory,customs,quota}` | 阶段 2 | 规划 |
| 阶段 5 | `finance-service/{fee,invoice,ledger,payment,costing}` + 结算计息引擎升级 | 阶段 3 + 阶段 4 | 规划 |
| 阶段 6 | `supply-chain-service/{machining,order,trace}` + `reporting` 读模型 | 按业务优先级 | 规划 |

**每个子域开工硬性门禁**：
1. 先在[模块归属与命名规范](../../development/模块归属与命名规范.md)及对应聚合 `README.md` 登记范围与表前缀，再建立 Maven 工程。
2. 统一采用六边形分包、中文 `package-info.java`、`BusinessObjects.Provider`、`ObjectFieldRoutes.Provider` 与非空 `*.fields.xml`。
3. 通过 `ArchitectureRulesTest`、`PackageDocumentationTest`、`GlobalRecordAuditTest`、`check-locales.mjs` 与 `check-operation-bindings.mjs`。
4. 关联文档：[供应链协议需求整理](supply-chain-agreement/供应链协议需求整理.md)、[供应链项目需求整理](supply-chain-project/供应链项目需求整理.md)、[供应链合同需求整理](supply-chain-contract/供应链合同需求整理.md)、[供应链合同详细设计](supply-chain-contract/供应链合同详细设计.md)。
