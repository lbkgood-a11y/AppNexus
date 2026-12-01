<#
.SYNOPSIS
使用随构建产物交付的 OpenTelemetry Java Agent 启动组合应用。
.PARAMETER ApplicationJar
组合应用可执行 JAR。其同目录须包含 Maven 打包生成的 opentelemetry-javaagent.jar。
.PARAMETER OtlpEndpoint
接收 OTLP HTTP/protobuf 的 Collector 基础 URL，必填。HTTP 仅用于本机验收，远程接收方使用 HTTPS。
.PARAMETER ApplicationArguments
可选的 Spring Boot 命令行参数，例如 --spring.profiles.active=local；生产配置和凭据从部署环境注入。
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [string]$ApplicationJar,
    [Parameter(Mandatory)]
    [uri]$OtlpEndpoint,
    [Parameter(ValueFromRemainingArguments)]
    [string[]]$ApplicationArguments
)

$ErrorActionPreference = 'Stop'
if (-not $OtlpEndpoint.IsAbsoluteUri -or $OtlpEndpoint.UserInfo -or $OtlpEndpoint.Query -or $OtlpEndpoint.Fragment -or
    ($OtlpEndpoint.Scheme -ne 'https' -and -not ($OtlpEndpoint.Scheme -eq 'http' -and $OtlpEndpoint.IsLoopback))) {
    throw 'OTLP 基础 URL 必须使用 HTTPS，或为本机验收使用 HTTP。URL 不得携带凭据、查询参数或片段。'
}
$resolvedJar = (Resolve-Path -LiteralPath $ApplicationJar).ProviderPath
$agent = (Resolve-Path -LiteralPath (Join-Path (Split-Path -Parent $resolvedJar) 'opentelemetry-javaagent.jar')).ProviderPath

# 统一 JVM 参数覆盖 Agent 的默认接收地址。只传播 W3C trace context，不转发调用方 baggage。
$javaArguments = @(
    "-javaagent:$agent"
    '-Dotel.service.name=appnexus-monolith'
    '-Dotel.propagators=tracecontext'
    "-Dotel.exporter.otlp.endpoint=$($OtlpEndpoint.AbsoluteUri.TrimEnd('/'))"
    '-Dotel.exporter.otlp.protocol=http/protobuf'
    '-Dotel.traces.exporter=otlp'
    '-Dotel.metrics.exporter=none'
    '-jar'
    $resolvedJar
)
# OTEL_LOGS_EXPORTER 可由运行环境设为 otlp。默认只保留应用控制台日志，便于直接接入已有日志采集。
if (-not $env:OTEL_LOGS_EXPORTER) {
    $javaArguments = @('-Dotel.logs.exporter=none') + $javaArguments
}
& java @javaArguments @ApplicationArguments
exit $LASTEXITCODE
