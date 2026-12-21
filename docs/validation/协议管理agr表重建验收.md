# 协议管理 agr_ 表重建验收

日期 2026-12-14。基线 `33592ec`，校验范围为当前工作区的 V269、迁移专用测试和设计说明。

目标是在 Flyway V268 之后实际建表、复制、换表并删除旧表。协议头、修订、明细、结算、条款及审批归供应链协议子域所有。受影响对象为租户域 `SupplyAgreement`。Controller 调用既有公开用例，应用端口由原 MyBatis 适配器执行，业务事务和可信主体仍由原链路负责。迁移由组合应用的 Flyway 执行，保留原 ID、租户、业务键、生成规则和审计值。

## 交付门禁

| 编号 | 适用性及理由 | 状态 | 证据 |
| --- | --- | --- | --- |
| G01 | 必审，协议六表物理重建 | 通过 | 隔离 MySQL 空库到达 V269，V268 存量升级后六张正式表的数据一致，旧表及替换表均已清理。 |
| G02 | 必审，迁移归协议模块 | 通过 | 迁移在协议模块的 `db/migration`，新测试使用单体已有测试包和 Flyway/Testcontainers。 |
| G03 | 必审，重建覆盖已授权读写 | 通过 | 反查 Controller、唯一 Provider、应用和六个 Mapper。读取、详情、引用与草稿变更的授权和拒绝用例通过；审批无权请求仍拒绝，错误码断言见 G04。 |
| G04 | 必审，回归真实协议入口 | 失败 | 读写及引用通过。审批 3 项失败，2 项提交返回幂等冲突，另 1 项实际拒绝的错误码与断言不同。 |
| G05 | 必审，租户组合外键和授权结果 | 通过 | 真实接口拒绝跨租户、无权限及撤权访问；重建的明细外键拒绝把原修订的明细移到其他租户。 |
| G06 | 必审，构建及回归 | 失败 | 编译、权限入口构建门禁和迁移测试通过，含审批的定向回归 Maven 退出 1。 |
| G07 | 必审，DDL 及测试注释 | 通过 | 新表注释及列类型复核，迁移说明 UTC、历史值复制、切换和故障语义，无新增配置。 |
| G08 | 必审，区分代码和部署 | 通过 | 本次在隔离库验收，无业务环境部署。 |
| G09 | 必审，复核声明同步 | 失败 | 存储变更无需升级业务声明。D12 的审批闭环验证受 G04 阻断。 |
| C01 | 未修改对象、操作、权限或配置模型 | 不适用 | 相关保护仍纳入 G03 回归。 |
| C02 | 未修改行范围、条件、Mapper SQL 或参数绑定 | 不适用 | 列及索引定义保留，真实作用域回归见 G03、G05。 |
| C03 | 未修改字段、投影或写入保护 | 不适用 | 既有字段矩阵与运行代码一致，历史快照逐列复制。 |
| C04 | 重建涉及自有表结构、审计及存量数据 | 通过 | 六张替换表首次声明单列 `id`、`tenant_id`、四审计列及中文注释。全库主键及审计测试 2 项通过，V268 升级测试逐列验证存量、微秒时间、生成列与租户外键。 |
| C05 | 迁移复制及切换涉及写入一致性 | 通过 | 迁移在暂停写入的隔离库保持六表一致，重复执行不重建。草稿业务写入、版本冲突、唯一键及拒绝用例通过。审批回归见 G04。 |
| C06 | 查询 SQL、行范围和索引列组合无变更 | 不适用 | 按 V260、V261 的最终结构重建，列、索引列顺序及唯一性与迁移前一致。 |
| C07 | 无页面、前端代码或样式变更 | 不适用 | 无浏览器布局交付。 |
| C08 | 仅在既有 Java 测试包增加用例 | 不适用 | 无生产类型移动、新包、模块或依赖变更。 |
| C09 | 有新增 Flyway 执行步骤 | 通过 | 空库应用 268 项迁移到达 V269，存量库从 V268 应用 V269 后 Flyway 校验成功，再次执行无需重复应用。执行及故障恢复见下文。 |
| C10 | 审批能力协议、配置与接入代码无变化 | 不适用 | 既有审批轮次纳入存量迁移和集成回归。 |

## 声明同步复核

| 差异位置 | 对象及操作 | 声明与处理 | 版本及验证 |
| --- | --- | --- | --- |
| V269 重建六张存储表 | `SupplyAgreement` 的查询、维护、引用与审批 | 复用 `SupplyAgreementDeclaration`。持久化表名仍为 `agr_agreement*`，声明使用稳定资源键 `supplychain.agreement`。公开语义、资源键和权限策略无变化，无需修改声明 | Flyway 增至 V269，Provider 保持版本 4，无需迁移授权快照。以 Mapper 契约、迁移及协议集成测试回归。 |

| 声明项 | 适用性与核对依据 |
| --- | --- |
| D01 | 适用。声明仍由 `SupplyAgreementDeclaration` 持有，所属租户交易对象及模块均一致。 |
| D02 | 适用。Controller 与同一声明的 `list`、`create`、`update`、`delete`、`reference`、`submit`、`change`、`discardChange`、`submitChange`、`terminate` 对应。 |
| D03 | 适用。复核 `SupplyAgreementController` 的声明引用和 Mapper 契约测试覆盖的页面绑定，无新增路径。 |
| D04 | 适用。统一准入继续读取租户成员和声明权限，检查无权读写用例。 |
| D05 | 适用。资源和范围条件沿用；查询继续绑定可信租户和范围，新表保留租户组合外键。 |
| D06 | 适用。字段响应类型及投影由原声明和适配器控制，存储复制保留相同列。 |
| D07 | 适用。提交、变更、终止仍绑定原工作流能力，审批轮次作为存量记录复制。Provider 无打印或消息能力绑定。 |
| D08 | 适用。业务事实和数据契约继续由原授权用例提供，金额与审计数据原值复制。 |
| D09 | 适用。仍使用原协议编号声明与业务唯一键 `(tenant_id, agreement_no)`。 |
| D10 | 适用。运行端口、写许可、审批执行和回调调用链未改，执行集成回归。 |
| D11 | 适用。业务识别、版本、审批引用和审计列复制原值。迁移 DDL 的故障边界见下文。 |
| D12 | 适用。迁移链、Mapper 契约、读取及写入回归通过。审批集成失败，未验证审批运行闭环。 |

权限复核覆盖三类风险。逐个核对 Controller 路由及唯一 Provider 的操作，未发现迁移引入遗漏声明。逐个复核 Mapper 的 `@PlatformScoped` 绑定，存储切换后仍使用相同正式表名及统一执行路径。真实读写用例验证跨租户、未授权和撤权请求无法绕过执行；审批接口的拒绝状态成立，错误码回归仍有失败。

## 执行与恢复

在 `backend` 使用 Java 21.0.13.1、Maven 3.10.3 和 Docker 中独立的 MySQL 8.4 测试库执行。报告位于 [单体应用 Surefire 输出](../../backend/applications/monolith-app/target/surefire-reports/)。

- `mvn.cmd -o -B -ntp -pl applications/monolith-app -am '-Dtest=SupplyAgreementTableMigrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test`。2026-12-14 15:31（UTC+8）退出 0，1 项通过，无失败、错误或跳过。从 V268 到 V269 的样本含 1 个协议、2 个互相衔接的修订，以及明细、结算、条款、审批各 1 条。验证六表整行快照、命名和清理、外键方向、跨租户拒绝及三方明细继承校验。
- `mvn.cmd -o -B -ntp -pl applications/monolith-app -am '-Dtest=GlobalRecordAuditTest#ownedTablesHaveAllFourColumns+ownedTablesHaveSingleIdPrimaryKey,SupplyAgreementReadIntegrationTest,SupplyAgreementWriteIntegrationTest,SupplyAgreementApprovalIntegrationTest,SupplyAgreementMapperContractTest' '-Dsurefire.failIfNoSpecifiedTests=false' test`。2026-12-14 15:35（UTC+8）退出 1，17 项中 14 项通过、3 项失败、0 错误、0 跳过。失败集中在 `SupplyAgreementApprovalIntegrationTest`。两次预期 204 的提交均返回 409 和 `BUSINESS_OBJECT_IDEMPOTENCY_CONFLICT`；普通成员提交返回 403，但错误码断言预期 `AGREEMENT_ACCESS_DENIED`，实际为 `OPERATION_NOT_AUTHORIZED`。
- `mvn.cmd -o -B -ntp -pl applications/monolith-app -am '-Dtest=SupplyAgreementApprovalIntegrationTest' '-Dspring.flyway.target=268' '-Dsurefire.reportNameSuffix=v268-baseline' '-Dsurefire.failIfNoSpecifiedTests=false' test`。2026-12-14 15:42（UTC+8）退出 1，3 项失败、0 错误、0 跳过。隔离库确认停在 V268，复现 V269 的全部三项审批断言失败，失败方法、断言行及实际响应相同。该组失败在执行 V269 前已经存在。

发布时在维护窗口暂停写协议表的应用实例和后台任务，保留迁移前数据库备份。按 Flyway 版本运行 V268、V269，确认 Flyway 成功、六张正式表存在且无替换表或退役表残留，再恢复应用流量。V269 在换表前失败时，正式表仍指向迁移源，核对失败步骤及残留替换表后清理并修复失败记录再重跑。若失败发生在换表后，正式表已经切换，核对保留的退役表和 Flyway 记录后决定补做清理或从备份恢复。MySQL DDL 独立提交，整份脚本无事务级回滚。

## 本机开发库执行记录

2026-12-14 15:57（UTC+8），用户授权保留数据升级本机 `127.0.0.1:3307/appnexus`。迁移前完整备份保存在本机 `backend/target/v269-local-20261214/appnexus-before-v269.sql`，备份目录限制账号访问。先在独立 MySQL 8.4.13 容器恢复备份，验证旧编号 V243 的升级路径，再对与备份一致且无其他数据库连接的本机库执行。

在同一事务中修复 10 条已执行迁移的版本映射，同步迁移权限、菜单固定标识及其引用并核对外键。Flyway 补跑 29 项上游迁移并执行 V268、V269，共执行 31 项。升级后的默认 Flyway 校验通过 268 条迁移，六张表无旧名、中间表或退役表残留。迁移前后逐行摘要一致，保留 3 条协议、3 条修订和 3 条条款。数据库级执行证据见备份目录的 `reconcile-live.log`、`migrate-live.log`。

结论为未满足交付门禁。隔离验证及本机 V269 数据库迁移已通过，V268 与 V269 均存在相同的 3 项审批回归失败。

## 2026-12-15 审批回归与迁移编号复核

基线为工作区 `e8055f5`。复用 `origin/main` 的 `f8197e3` 中核算组 V270、法人组织 V271、本币字段声明及回归修复，保留本轮协议表重建 V269。旧本机库已登记核算组 V258 与法人组织 V259，衔接新编号前需在其备份副本上验证。本轮仅使用独立测试容器执行迁移。

`ObjectExecutionService` 保存 `Descriptor.fields` 定义的流程匹配事实。`WorkflowRuntime` 授权后读取并校验任务使用的审批快照，其中 `agreementNo` 等字段有独立用途。`TenantBindingService.verifyApproval` 现在按同一 `Descriptor.fields` 提取匹配事实，再复用原有的租户、账号、对象、版本和事实复核，最后检查审批用途和入口。匹配事实缺失或改值仍会触发幂等冲突。

| 差异 | 受影响对象和操作 | 声明及版本 |
| --- | --- | --- |
| 公共审批校验使用同口径的事实 | `SupplyAgreement.submit/submitChange/terminate`，以及同一公共审批入口的 `Product`、`InboundNotice` 等对象 | 原 Provider 决定事实和审批数据契约。仅校准执行侧复核，无字段定义、权限、绑定版本、存量快照格式或数据迁移变化。 |
| 恢复法人本币操作字段、更新错误目录 | `OrganizationUnit.create/update/list/move` | 复用主线的 Provider 版本 7。`localCurrency` 来源为 `tenant_organization_unit.local_currency`，由原操作的入参白名单和响应投影执行，权限和行范围沿用既有契约。错误目录对应现有组织、协议错误码。 |
| 迁移版本调整 | 核算组、法人组织、`SupplyAgreement` | 核算组、法人组织脚本原样更名为 V270、V271。主线 V258 和 V259 保留。V269 仍保留协议六表的正式表名和数据。核算组完整功能仍由其详细设计和验收跟踪。 |

### D01–D12 声明复核

| 项 | 适用性和证据 |
| --- | --- |
| D01 | 协议及组织复用各自唯一 Provider。组织版本 7 对应本币字段变更。公共复核读取原对象定义。 |
| D02 | 协议三个审批操作沿用各自定义和授权。组织原操作集合仍由 `OrganizationUnitDeclaration` 声明。 |
| D03 | 协议和组织 Controller 沿用原操作绑定及路由。审批回调沿用工作流内部可靠交付。 |
| D04 | 仍由租户端点准入、公共运行准入以及审批任务授权执行。测试区分同租户无权账号的统一端点错误与跨租户拒绝。 |
| D05 | 协议和组织各自数据资源、行范围及 SQL 不变。审批仍从可信租户读取冻结记录，V269 的组合外键验证见上。 |
| D06 | 审批快照由既有授权投影生成。组织本币随声明投影，集成用例验证伪造租户字段被拒绝。 |
| D07 | 三用途继续使用现有工作流能力及终态声明。组织本币为直接维护，无新增专业能力绑定。 |
| D08 | 审批校验按 `Descriptor.fields` 比对绑定事实。完整审批快照由原 `Capability` 数据契约校验。`OrganizationUnit` 同步声明新增物理字段。协议 `fieldModel()` 全量字段和操作读写矩阵仍待补齐。 |
| D09 | 协议编号及唯一键沿用原契约。组织本币与核算组脚本改号不改变发号逻辑。 |
| D10 | 公共执行读取协议冻结记录并分派至工作流，审批完成后仍通过同一运行端口回写。组织沿用原业务端口和读写投影。 |
| D11 | 绑定版本、快照存储、事务与可信交付协议沿用既有实现。业务事实不符仍失败，定向用例覆盖终态重放、旧轮次及伪造回调。 |
| D12 | 本轮最终运行证据及未验证项见下表。协议字段模型、旧开发库衔接和一期其他未完成验收仍须跟踪。 |

### 本轮交付门禁

| 编号 | 适用性与状态 | 证据与未验证项 |
| --- | --- | --- |
| G01 | 必审，未验证 | 本轮范围为移除启动时迁移冲突及修复审批快照复核。实库主流程尚未执行。 |
| G02 | 必审，通过 | 公共复核归平台业务对象模块，组织本币归组织用例，物理表和 V269 归协议子域。复用原模块、端口和事务。 |
| G03 | 必审，未验证 | 原 Provider 与授权执行仍接入，权限门禁核对 576 个登记项，无新增违规。真实角色、成员和记录授权仍待重跑。 |
| G04 | 必审，未验证 | 离线用例覆盖合法快照、缺失事实和改值拒绝。HTTP 提交、流程实例与终态回写受测试容器阻断。 |
| G05 | 必审，未验证 | 代码仍按租户与账号读取解析，检查对象、依据版本和事实。真实跨租户、撤权及无副作用场景本轮未执行。 |
| G06 | 必审，未验证 | 已执行后端编译、定向离线回归和权限构建门禁。隔离数据库套件在 Testcontainers 初始化阶段退出。 |
| G07 | 必审，通过 | 接口中文文档明确审批快照来源，组织本币的重要参数与字段来源同步说明。错误目录生成检查通过，覆盖 408 个错误码及 855 条映射。 |
| G08 | 必审，通过 | 本轮未部署，未向开发库执行迁移。Maven `clean` 清除了 `backend/target`，原路径的迁移前备份及此前验收日志已不可见。工作区、桌面、文档、下载和可访问临时目录内未找到该备份副本。卷影副本查询需要 Windows 管理员权限。 |
| G09 | 必审，未验证 | 声明差异及 D01–D12 见上。协议全量字段模型与真实执行闭环仍待验证，原对象配置与快照兼容性待实测。 |
| C01 | 组织声明变更，未验证 | 法人本币复用 `OrganizationUnit` 原操作及权限，字段模型和版本同步。组织 HTTP 实库正反向用例未启动。 |
| C02 | 行范围声明和执行 SQL 未修改，不适用 | 既有行范围待随 G05 回归。 |
| C03 | 组织本币字段投影适用，未验证 | 保留 `bind`/`output` 执行及失败关闭。租户字段越界输入等正反向集成验证待执行。 |
| C04 | 数据库迁移适用，未验证 | 源码扫描没有重复迁移编号。V270、V271 的内容与远端主线逐字节一致。V268 至 V269 升级检查、全库主键与审计字段、本机旧编号衔接待验证。 |
| C05 | 审批事务和幂等适用，未验证 | 离线通过匹配事实复核，真实审批失败回滚、重复或伪造回调和旧轮次仍待验证。 |
| C06 | 未修改业务查询和授权查询，不适用 | 保留原查询及原索引列定义。主线 V258 索引脚本无改动。 |
| C07 | 本轮无前端代码、布局或路由改动，不适用 | 一期此前的浏览器验收继续独立跟踪。 |
| C08 | 无新 Java 包、模块或跨模块依赖，不适用 | 用例放入既有测试包，编译期依赖沿用原配置。 |
| C09 | 异常目录及迁移兼容性适用，未验证 | 错误目录静态检查通过。旧库历史映射及实库错误契约回归仍待执行。 |
| C10 | 公共审批复核适用，未验证 | CAP01–CAP12 见下。Docker 启动失败导致运行闭环待验证。 |

### 审批能力声明复核

| 项 | 适用性与证据 |
| --- | --- |
| CAP01 | 使用原审批能力引用和原版本，公开标识无变化。 |
| CAP02 | 保留用户触发的三个业务操作、可信租户账号及内部终态交付。 |
| CAP03 | 任务快照沿用原 `Capability.schema()`，绑定事实投影沿用 `Descriptor.fields`。离线验证缺失及变更事实被拒绝。 |
| CAP04 | 流程回执、终态及写回字段沿用原契约，真实回写待验证。 |
| CAP05 | 租户绑定配置字段、发布规则及实例所有权协议无改动。 |
| CAP06 | 继续使用对象准入、行范围和字段授权链，实际撤权及跨租户待实测。 |
| CAP07 | 原冻结、流程启动及事务边界继续生效，回调交付测试未启动。 |
| CAP08 | 解析记录仍按租户、账号、请求去重，事实完整比对。重复回调、启动回滚待实测。 |
| CAP09 | 复用 `StandardCapabilityDrivers` 和工作流公开端口，组合应用编译通过，运行装配待验证。 |
| CAP10 | 对象声明、租户绑定、流程用途和入口均由原契约引用。协议、商品和入库通知回归已纳入定向命令，实库用例未启动。 |
| CAP11 | 数据结构与能力版本不变，既有解析快照无需转换。Flyway 迁移编号调整的旧库衔接单独按 C04 跟踪。 |
| CAP12 | 离线异常断言仅含稳定错误码，真实流程及权限证据待补。 |

### 执行记录

2026-12-15 使用 Windows、Java 21.0.13.1、Maven 3.10.3 和本机 Maven 依赖缓存。以下两个 Maven 命令均在 `backend` 执行。

```powershell
mvn.cmd -o -B -ntp -T 2 '-Dmaven.repo.local=C:/Users/lenovo/.m2/repository' -pl applications/monolith-app -am '-Dtest=SupplyAgreementApprovalIntegrationTest,SupplyAgreementMapperContractTest,SupplyAgreementReadIntegrationTest,SupplyAgreementWriteIntegrationTest,SupplyAgreementTableMigrationTest,OrganizationFieldModelIntegrationTest,OrganizationErrorHttpTest,ProductApprovalWorkflowIntegrationTest,InboundNoticeApprovalIntegrationTest,GlobalRecordAuditTest#ownedTablesHaveAllFourColumns+ownedTablesHaveSingleIdPrimaryKey,AgreementDomainTest,ObjectExecutionServiceTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
mvn.cmd -o -B -ntp -T 2 '-Dmaven.repo.local=C:/Users/lenovo/.m2/repository' -pl applications/monolith-app -am '-Dtest=TenantBindingServiceTest,ObjectExecutionServiceTest,AgreementDomainTest,SupplyAgreementMapperContractTest,OrganizationErrorHttpTest' '-Dsurefire.failIfNoSpecifiedTests=false' '-Dsurefire.reportNameSuffix=approval-offline-final' test
```

- 15:37（UTC+8）的实库回归退出 1。单体模块 27 项中 10 项通过，17 项在 Testcontainers 初始化阶段出错，无断言失败或跳过。该次未执行 Flyway 及实库业务断言。经授权重启 Docker 后，WSL 先报告 `ERROR_NO_SYSTEM_RESOURCES`，随后引擎启动仍超时。日志为 `backend/agreement-approval-final.log`。
- 15:40（UTC+8）的离线回归退出 0。共 29 项通过，0 失败、0 错误、0 跳过。平台业务对象用例 13 项，协议领域用例 6 项，协议 Mapper 契约 4 项，组织 HTTP 错误契约 6 项。日志为 `backend/agreement-approval-offline-final.log`，Surefire 报告后缀为 `approval-offline-final`。
- 权限构建门禁和 `node scripts/generate-error-catalog.mjs --check` 均通过。新增迁移、权限例外及跳过列表未用于规避校验。

结论为**未满足交付门禁**。隔离库审批主流程、迁移及全库审计回归尚待执行，协议全量字段模型及一期剩余门禁继续跟踪。本轮未部署，未向开发库执行迁移。

### Docker 恢复后的补验

2026-12-15 15:48（UTC+8），Docker 29.10.1 下的隔离 MySQL 8.4 通过 `SupplyAgreementTableMigrationTest`。Flyway 应用 267 项到 V268，注入包含审批记录的六表样本后仅执行 V269。六表快照、租户组合外键、生成列约束、清理及重复执行检查通过。Flyway 可解析并校验包括 V270、V271 在内的 270 项迁移，V270、V271 在这次指定目标的迁移测试中未执行。

同次 Maven 退出 1。单体测试 27 项中 11 项通过、16 项启动错误、0 项断言失败、0 跳过。MySQL 和 Valkey 正常启动，Spring 启动被四个残留编译文件阻断。`javap` 证实 `PlatformApplication.class` 写有未解析的 `LBulkWarehousingConfiguration;` 常量和 `Unresolved compilation problems`。确认源码导入正确后，仅删除四个含有该错误标记且被 Git 忽略的生成类，使用 Maven 重编。详细输出见 `backend/agreement-approval-docker-recheck.log` 和 `docker-recheck` 后缀的 Surefire 报告。
