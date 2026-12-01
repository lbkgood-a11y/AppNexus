# OpenTelemetry 日志与调用链验收

日期为 2026-12-01。范围为 Java 21 组合应用、HTTP 访问日志与系统异常关联、合作方调用审计，以及 OTLP 传输和 Jaeger 查询。

## 运行环境与证据

本次在隔离环境运行 Spring Boot 4.1.2、真实 Tomcat、MySQL 8.4、Valkey 8、OpenTelemetry Java Agent 2.28.1 和 Jaeger 2.15.0。正常应用的现有数据目录无需迁移。运行前置配置、部署步骤与原启动方式恢复见 [运行说明](../design/OpenTelemetry运行说明.md)。

## 交付门禁

| 门禁 | 适用性与结果 | 依据 |
| --- | --- | --- |
| G01 | 适用 | 路由、响应头、日志、合作方审计、OTLP 查询与 span 耗时。范围从 Servlet 应用进入时计算。 |
| G02 | 适用 | 请求过滤器归组合装配，API 依赖归组合应用，现有合作方过滤器消费 HTTP 响应头。业务核心、持久化、事务边界与自有表归属保持原声明。 |
| G03 | 适用 | 普通请求与合作方认证沿原统一准入，新增过滤器仅写入诊断标识，不参与身份或权限决策。 |
| G04 | 适用 | 真实请求、日志、审计和接收端证据见本记录。 |
| G05 | 适用 | 验证拒绝请求、伪造关联头、合作方租户隔离及不带原始 URL 或 SQL 的存储。 |
| G06 | 适用 | 构建和回归命令及结果见本记录。 |
| G07 | 适用 | Java 文档注释、配置默认与单位、接收方和凭据要求见实现及运行说明。 |
| G08 | 适用 | 隔离运行环境留证。生产入口及生产采集管线等待目标环境部署和复验。 |
| G09 | 适用 | 与现有对象和操作逐项复核，见下表。 |
| C01 | 不适用 | 沿用原路由、业务对象声明、权限码与授权执行。 |
| C02 | 不适用 | 原查询与租户范围条件保持原实现。 |
| C03 | 适用 | 实际存储的 span 检查诊断数据，访问日志仅记录路由模板。合作方响应字段保护沿现有回归。 |
| C04 | 适用 | 现有调用审计记录使用新的关联标识，schema 和写入语句保持原定义；真实 MySQL 验证新值与 HTTP 响应头一致。 |
| C05 | 不适用 | 审计开始、完成状态及业务事务编排保持原实现。 |
| C06 | 不适用 | 查询计划、分页和索引保持原实现。 |
| C07 | 适用 | 管理端公共错误格式支持 W3C trace ID。真实已认证错误文案管理页面验证布局和错误编号展示，见前端执行结果。 |
| C08 | 适用 | 组合应用读取 OpenTelemetry API，类型位于既有包；执行架构、包说明、职责落位与分层回归。 |
| C09 | 适用 | 新增普通请求响应头，现有合作方头和 5xx 字段继续使用，关联标识统一为 32 位十六进制。依赖版本、许可证与恢复方式有记录。 |
| C10 | 不适用 | 技术遥测不触发业务通用能力。 |

## 声明同步复核

从普通 HTTP 请求、合作方字典读取、OAuth Token 端点、系统错误出口与原审计写入反查。业务对象影响面是已有合作方调用与集成客户端管理，业务操作仍通过既有 API、权限和租户策略。诊断标识进入原错误诊断属性和通用 HTTP 响应头，管理端沿原错误提示展示。历史审计标识可由原记录直接查询，无版本或迁移需求。

| 项 | 结论及证据 |
| --- | --- |
| D01 | 原业务对象身份、归属和版本沿用。请求过滤器属于组合应用的技术诊断。 |
| D02 | 原合作方字典操作、集成客户端管理、Token 与错误端点方法、路由沿用。 |
| D03 | 技术过滤器先于安全链，不新增 Controller、页面、接口或操作引用。 |
| D04 | 请求关联号不进入认证和授权输入。隔离 Tomcat 验证匿名请求拒绝与有效合作方凭据。 |
| D05 | 字典行范围与查询谓词沿用，合作方原测试验证只读固定租户数据。 |
| D06 | 原字段权限与 DTO 不变，访问日志只记录路由模板，Jaeger 移除原始 URL 和 SQL。 |
| D07 | 不适用。无工作流、打印、消息及业务能力触发变化。 |
| D08 | 业务数据字段无变动。诊断字段由当前 span 或组合应用请求过滤器提供。 |
| D09 | 不适用。业务编码、发号规则和入口没有变化。 |
| D10 | 原合作方执行路径由真实 OAuth token、Valkey 限流和 MySQL 查询接入。 |
| D11 | 现有审计表使用相同写入 SQL，无 schema、版本、租户绑定或事务迁移。 |
| D12 | 对照现有入口、认证准入、审计记录及 Jaeger 查询。生产环境另需依据目标 Collector 和发布入口核验。 |

## 后端执行结果

- 构建：`mvn -B -f backend/pom.xml -pl applications/monolith-app -am package -DskipTests -Dappnexus.build.directory=target-observability` 成功。后续 `verify` 打包产物同时包含应用和 Agent。Maven 打包的 Agent 与真实运行使用的 Agent SHA-256 一致。
- 测试：`mvn -B -f backend/pom.xml -pl applications/monolith-app,architecture-tests -am verify -Dtest=IntegrationClientTest,ApplicationErrorHttpTest,AppExceptionHttpTest,ArchitectureRulesTest,PackageDocumentationTest,ServiceLayerBoundaryTest,TypePlacementRulesTest -Dsurefire.failIfNoSpecifiedTests=false -Dappnexus.build.directory=target-observability -DargLine=-javaagent:D:/AppNexus/.local/observability/opentelemetry-javaagent.jar`。Agent 通过 OTLP HTTP/protobuf 向本机 Jaeger 发送 traces。组合应用 23 项、架构 24 项，零失败、零错误、零跳过。访问入口门禁新增未登记数为 0。
- `jaeger validate --config=scripts/jaeger-local.yaml` 和 `git diff --check` 通过。PowerShell 启动脚本通过语法检查。
- 隔离库执行仓库当前 V1–V229 的 229 条既有 Flyway 迁移。本次改动未添加迁移。

真实 HTTP 样本从启用 Agent 的 Java HTTP 客户端进入 Tomcat，经过原安全链到 MySQL 和 Valkey。Jaeger HTTP 查询逐段核对 trace ID、父子关系及正耗时，确认查询结果不含配置删除的 URL 原文及 SQL 属性。耗时是隔离环境中的单次实测。

| 请求 | 响应与关联 | Jaeger 单次实测 |
| --- | --- | --- |
| 普通 `GET /api/tenants` | `401`，客户端自报的 `X-Trace-Id` 被忽略。响应头、访问日志及 Jaeger 使用 `8f1d82d860df323800e8b50048503056`。 | 客户端 579.300 ms，HTTP 服务端 245.223 ms，MySQL 查询 2.893 ms，Valkey HMSET 3.168 ms。 |
| 合作方 `GET /v1/dictionaries/sample/items` | `200`，真实 OAuth 客户端凭据获取令牌。响应头、访问日志、合作方日志、MySQL `integration_call_audit.trace_id` 和 Jaeger 使用 `8cedbbd4c9cae25367e952c7d9cd4135`。 | 客户端 427.990 ms，HTTP 服务端 423.548 ms，OAuth 授权查询 4.030 ms，审计 INSERT 31.236 ms，Valkey EVALSHA/EVAL 3.366/3.845 ms，审计 UPDATE 16.460 ms。 |

原始回归日志位于 `.local/observability/verify.log`。已核对的日志、span ID、父 span、数据库类型及毫秒耗时见 `.local/observability/http-trace-evidence.json`。Jaeger UI 使用本地内存存储。生产部署、生产日志导出与下游独立服务的联调未验证。

## 前端执行结果

- Node 24 管理端 `pnpm -C frontend --filter @appnexus/admin test src/httpErrors.test.ts` 通过，22 项。管理端类型检查及生产构建成功。保留 Vite 既有配置加载和混合导入提示。
- Edge 通过真实本地后台登录，读取错误文案管理 API 并渲染页面。宿主为 `.error-message-page.main-content`。在 1440×900 浅色、1024×768 深色、390×844 系统主题下，应用壳设置的 0、8、24 px 区块间距实时传递至实际页面。宿主外边距为 8 px，内边距、边框及圆角为 0 px。
- 浏览器拦截同一页面的目录请求并注入带真实样本编号的 HTTP 500，确认中文与英文界面均完整显示 32 位 trace ID。这里的注入仅用于前端失败反馈，后端链路由上述独立真实流量验证。证据见 `.local/observability/admin-browser-evidence.json` 、`.local/observability/admin-trace-reference.png` 和 `.local/observability/admin-trace-reference-en.png`。
