<#
.SYNOPSIS
初始化正式平台应用的本机开发环境。
.DESCRIPTION
在当前 PowerShell 进程设置数据库、Valkey、BFF 和签名密钥参数。
首次生成随机凭据并保留到已被 Git 忽略的 .local/environment.json，后续优先沿用已有值。
该文件仅用于本机开发，不代替生产密钥管理，也不会重置已经初始化的数据库账号。
.PARAMETER ReuseOnly
仅供本机重启，默认关闭。启用后缺少现有凭据或签名库即停止，不生成或重写本地配置。
.NOTES
应在后续启动后端的同一终端执行；依赖 Java keytool，随机密钥均不打印。
新增 MFA 参数及严格 JSON 凭据项中文说明见 docs/design/第一期收尾执行记录.md 的“配置与部署”。
#>
param([switch]$ReuseOnly)
$ErrorActionPreference = "Stop"
$workspaceRoot = Split-Path $PSScriptRoot -Parent
$localDirectory = Join-Path $workspaceRoot ".local"
# 本机凭据文件路径，已由 .gitignore 排除；不得提交或复制到公开位置。
$environmentFile = Join-Path $localDirectory "environment.json"
if ($ReuseOnly) {
    if (!(Test-Path -LiteralPath $environmentFile -PathType Leaf) -or
        !(Test-Path -LiteralPath (Join-Path $localDirectory 'signing.p12') -PathType Leaf)) {
        throw 'Existing local environment and signing store required.'
    }
} else {
    New-Item -ItemType Directory -Force -Path $localDirectory | Out-Null
}
if (Test-Path -LiteralPath $environmentFile) {
    $saved = Get-Content -Raw -LiteralPath $environmentFile | ConvertFrom-Json -AsHashtable
    foreach ($name in $saved.Keys) {
        if (-not [Environment]::GetEnvironmentVariable($name, "Process")) {
            [Environment]::SetEnvironmentVariable($name, $saved[$name], "Process")
        }
    }
}
$secrets = @{}
foreach ($name in @("APP_DATABASE_PASSWORD", "APP_DATABASE_ROOT_PASSWORD", "APP_VALKEY_PASSWORD",
                    "APP_BFF_SECRET", "APP_BOOTSTRAP_PASSWORD", "APP_SIGNING_KEY_PASSWORD",
                    # MFA 专用 AES-256 密钥：缺省生成 32 随机字节并以 Base64 持久保留，仅本机开发；重启不得轮换，生产使用部署密钥存储。
                    "APP_MFA_ENCRYPTION_KEY")) {
    if (-not [Environment]::GetEnvironmentVariable($name, "Process")) {
        if ($ReuseOnly) { throw "Missing local setting: $name" }
        # 每个凭据使用 32 字节密码学随机数，Base64 编码后保存；单位为字节。
        $randomBytes = [byte[]]::new(32)
        [System.Security.Cryptography.RandomNumberGenerator]::Fill($randomBytes)
        [Environment]::SetEnvironmentVariable($name, [Convert]::ToBase64String($randomBytes), "Process")
    }
    $secrets[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
}
# 首次平台管理员登录名默认 admin；仅在数据库尚未初始化时创建账号并授予平台身份，不作为重置入口。
if (-not $env:APP_BOOTSTRAP_USERNAME) { $env:APP_BOOTSTRAP_USERNAME = "admin" }
$secrets["APP_BOOTSTRAP_USERNAME"] = $env:APP_BOOTSTRAP_USERNAME
# 高德安全密钥目录：本机默认 .local/amap-secrets；只存按公开 Web Key 命名的 jscode 文件，不生成或猜测密钥，缺文件时代理返回503。生产须使用服务账号专属的安全目录。
if (-not $env:APP_AMAP_SECRET_DIRECTORY) { $env:APP_AMAP_SECRET_DIRECTORY = Join-Path $localDirectory "amap-secrets" }
$secrets["APP_AMAP_SECRET_DIRECTORY"] = $env:APP_AMAP_SECRET_DIRECTORY
if (!$ReuseOnly) { $secrets | ConvertTo-Json | Set-Content -LiteralPath $environmentFile }
# MySQL 使用本机 3307 端口和 UTC 时间语义，与 Compose 的端口映射保持一致。
$env:APP_DATABASE_URL = "jdbc:mysql://localhost:3307/appnexus?preserveInstants=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
# 应用数据库账号固定为 appnexus，与 Compose 初始化账号一致。
$env:APP_DATABASE_USERNAME = "appnexus"
# 本机 Valkey 主机，默认 localhost；仅用于开发环境。
$env:APP_VALKEY_HOST = "localhost"
# Valkey 本机端口 6380，对应容器内部 6379。
$env:APP_VALKEY_PORT = "6380"
# 浏览器访问授权服务器的公开地址，使用前端开发代理 8848 端口，不带末尾斜杠。
$env:APP_PUBLIC_URL = "http://localhost:8848"
# 登录成功或失败后返回的前端地址，与浏览器访问的主机名保持一致。
$env:APP_FRONTEND_URL = "http://localhost:8848"
# 持久 PKCS12 文件路径；存在时沿用，不随应用重启重新生成。
$env:APP_SIGNING_KEY_STORE = Join-Path $localDirectory "signing.p12"
if (-not (Test-Path -LiteralPath $env:APP_SIGNING_KEY_STORE)) {
    if ($ReuseOnly) { throw 'Existing signing store required.' }
    # 首次生成 RSA 3072 位密钥，别名 appnexus，证书有效期 365 天；口令从环境变量读取。
    & keytool -genkeypair -alias appnexus -keyalg RSA -keysize 3072 -storetype PKCS12 -keystore $env:APP_SIGNING_KEY_STORE -storepass:env APP_SIGNING_KEY_PASSWORD -dname "CN=AppNexus Local" -validity 365 -noprompt
    if ($LASTEXITCODE -ne 0) { throw "Signing key initialization failed" }
}
# 本机工作流引擎与 API 默认启用（true）；APP_WORKFLOW_ENGINE_ENABLED 可显式覆盖为 false。仅适用于已完成 V47—V49 迁移的 local 环境，不改变生产默认 false；首次启动由 Flyway 先执行受控迁移。
if (-not $env:APP_WORKFLOW_ENGINE_ENABLED) { $env:APP_WORKFLOW_ENGINE_ENABLED = "true" }
# 本机可靠交付扫描默认关闭（false）；真实业务适配器具备持久幂等后才可通过 APP_WORKFLOW_WORKER_ENABLED 显式开启，不因启用菜单自动开启。
if (-not $env:APP_WORKFLOW_WORKER_ENABLED) { $env:APP_WORKFLOW_WORKER_ENABLED = "false" }
Write-Host "Local environment initialized. Secrets are stored in ignored .local/environment.json for local development only."
# 开发阶段平台写操作暂不强制 MFA，默认 false；仅本机 local 启动生效，显式 APP_MFA_REQUIRE_PLATFORM=true 可恢复。个人主动绑定、登录验证和敏感自助操作规则不变。
if (-not $env:APP_MFA_REQUIRE_PLATFORM) { $env:APP_MFA_REQUIRE_PLATFORM = "false" }
