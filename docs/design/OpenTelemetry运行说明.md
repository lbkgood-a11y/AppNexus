# OpenTelemetry 日志关联与调用链运行说明

Java 21 组合应用使用 OpenTelemetry Java Agent 采集 HTTP 服务端、HTTP 客户端、JDBC、Lettuce 等受支持的调用。Java Agent 由 Maven 一并打包，版本为 2.28.1。应用通过 Boot BOM 管理的 OpenTelemetry API 1.62.0 读取当前 trace。Agent 与 API 均为 Apache-2.0。

## 构建与启用

```powershell
mvn -f backend/pom.xml -pl applications/monolith-app -am package -DskipTests
```

组合应用的构建目录中包含 `monolith-app-0.1.0-SNAPSHOT.jar` 和 `opentelemetry-javaagent.jar`。部署时将两者放在同一目录，并使用现有应用环境变量提供数据库、会话和签名配置。

本地验收使用 Jaeger 2.15.0 可执行文件启动 OTLP 接收和查询服务：

```powershell
jaeger --config=scripts/jaeger-local.yaml
./scripts/start-monolith-observed.ps1 -ApplicationJar ./backend/applications/monolith-app/target/monolith-app-0.1.0-SNAPSHOT.jar -OtlpEndpoint http://127.0.0.1:14318 -ApplicationArguments '--spring.profiles.active=local'
```

生产运行入口同样在 JVM 启动时加载 Agent，并将 OTLP 发送到有访问控制的 Collector。生产 Collector 需提供 TLS、相应存储和访问控制，并在持久化前删除 URL 原文、SQL 语句和异常事件正文。可通过环境注入 `OTEL_EXPORTER_OTLP_HEADERS` 配置 Collector 认证，缺省不发送自定义认证头。默认继续通过应用控制台采集日志。已有 OTLP 日志接收和脱敏管线时，可设置 `OTEL_LOGS_EXPORTER=otlp` 追加日志导出。固定使用 W3C Trace Context。公共网关处按信任边界过滤外部 `traceparent` 和 `tracestate`；允许从可信上游续接。采样沿用 Agent 缺省的 `parentbased_always_on`，可以用 `OTEL_TRACES_SAMPLER` 在运行环境调整。

## 按 traceId 排障

1. 从 HTTP 响应头 `X-Trace-Id` 或系统错误响应体 `traceId` 获取编号。在合作方 API 的已认证调用中，原审计记录沿用相同编号。管理端错误提示同时识别旧 UUID 和 W3C 追踪编号。
2. 在应用控制台日志按 `traceId` 查询。每条访问日志包含方法、路由模板、状态和毫秒耗时。应用日志在有效 span 中同时包含 `spanId`。
3. 在本地 Jaeger 的 `http://127.0.0.1:16686/trace/<traceId>` 查看各段开始时间、父子关系和耗时。日志关联编号可在未采样时继续使用，Jaeger 只显示实际导出的 trace。
4. 若启用后出现启动或导出故障，查看 Agent 启动信息和 Collector 健康状态。可使用原 Java 启动命令恢复应用，响应头、日志和审计仍用同一应用生成编号。此功能不需要数据库迁移。

浏览器的静态资源和页面内部交互时间不在 Java Agent 的采集范围内。当前 `traceId` 从进入 Java HTTP 应用的请求开始覆盖服务端处理和受支持的下游调用。对于独立后台任务，只有其活动 span 内的日志具有追踪字段。
