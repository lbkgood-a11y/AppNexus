<#
.SYNOPSIS
    AppNexus 本地一键体检脚本（人 + AI 协作提交前自检入口）。
.DESCRIPTION
    按从快到慢的顺序串联仓库核心静态门禁、AI 防绕过检查、前端构建/测试及后端架构与审计测试，
    帮助初级工程师与 AI 在提交前一次性暴露架构、权限、词典、错误目录与审计缺口。
.PARAMETER Mode
    体检模式：
    - Quick（默认）：执行 AI 防绕过检查、双语词典校验、前端操作绑定校验、全局错误目录校验、
      管理端核心单测与类型检查；通常在 1 分钟内完成。
    - Full：在 Quick 基础上增加前端生产构建（vite build）与后端架构/包文档门禁测试。
.PARAMETER WithDb
    可选开关：附加执行真实 MySQL Testcontainers 全表主键与四审计列门禁（GlobalRecordAuditTest），
    需要本机 Docker 引擎运行。
.PARAMETER BaseRef
    可选 Git 基准引用（如 origin/main）；传给 check-ai-guardrails.mjs 对比分支差异，缺省检查当前工作区。
.PARAMETER AllowExclusions
    可选开关：仅在架构评审明确批准修改门禁例外清单时使用，透传给 check-ai-guardrails.mjs。
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/verify-local.ps1
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/verify-local.ps1 -Mode Full -WithDb
#>
[CmdletBinding()]
param(
    [ValidateSet("Quick", "Full")]
    [string]$Mode = "Quick",
    [switch]$WithDb,
    [string]$BaseRef = "",
    [switch]$AllowExclusions
)

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$Results = New-Object System.Collections.Generic.List[object]

function Invoke-Check {
    param(
        [string]$Name,
        [string]$Hint,
        [scriptblock]$Action
    )
    Write-Host ""
    Write-Host "==> [$Name]" -ForegroundColor Cyan
    $sw = [System.Diagnostics.Stopwatch]::StartNew()
    $global:LASTEXITCODE = 0
    $passed = $false
    try {
        & $Action
        if ($LASTEXITCODE -eq 0 -or $null -eq $LASTEXITCODE) {
            $passed = $true
        }
    } catch {
        Write-Host $_ -ForegroundColor Red
        $passed = $false
    }
    $sw.Stop()
    $status = if ($passed) { "PASS" } else { "FAIL" }
    $color = if ($passed) { "Green" } else { "Red" }
    Write-Host ("    [{0}] {1} ({2:N1}s)" -f $status, $Name, $sw.Elapsed.TotalSeconds) -ForegroundColor $color
    if (-not $passed -and $Hint) {
        Write-Host "    修复指引: $Hint" -ForegroundColor Yellow
    }
    $Results.Add([PSCustomObject]@{
        Check = $Name
        Status = $status
        Seconds = [math]::Round($sw.Elapsed.TotalSeconds, 1)
    }) | Out-Null
}

# 1. AI 防绕过红线门禁
$guardArgs = @((Join-Path $RepoRoot "scripts\check-ai-guardrails.mjs"))
if ($BaseRef) { $guardArgs += @("--base", $BaseRef) }
if ($AllowExclusions) { $guardArgs += "--allow-exclusions" }
Invoke-Check -Name "AI Guardrails (防绕过红线)" `
    -Hint "检查是否篡改历史 Flyway、扩张门禁例外、跳过测试、手写 /bff/csrf、领域包导入 @/ 或遗漏 package-info.java。" `
    -Action { & node @guardArgs }

# 2. 双语词典重复键与对称性门禁
Invoke-Check -Name "Locales Gate (中英词典重复键与对称性)" `
    -Hint "合并 zh-CN.yaml / en.yaml 重复键并补齐对称词条及 {param} 占位符。" `
    -Action { & node (Join-Path $RepoRoot "frontend\scripts\check-locales.mjs") }

# 3. 前端操作绑定门禁
Invoke-Check -Name "Operation Bindings Gate (前端操作绑定)" `
    -Hint "为新增业务按钮补齐 v-operation='\"Object.operation\"'，禁止随意扩张 operation-ui-exclusions.json。" `
    -Action { & node (Join-Path $RepoRoot "frontend\scripts\check-operation-bindings.mjs") }

# 4. 全局错误目录一致性门禁
Invoke-Check -Name "Error Catalog Gate (全局错误码目录)" `
    -Hint "运行 node scripts/generate-error-catalog.mjs 同步新增错误码与中英文文案。" `
    -Action { & node (Join-Path $RepoRoot "scripts\generate-error-catalog.mjs") "--check" }

# 5. 可复用资产索引一致性门禁
Invoke-Check -Name "Reusable Asset Catalog Gate (可复用资产索引)" `
    -Hint "新增或修改公开 UI 组件、前端业务模块 exports 或后端 api 接口后，运行 node scripts/generate-asset-catalog.mjs 同步索引。" `
    -Action { & node (Join-Path $RepoRoot "scripts\generate-asset-catalog.mjs") "--check" }

# 5. 前端核心单测与类型检查
Invoke-Check -Name "Frontend Admin Core Tests (HTTP/路由单测)" `
    -Hint "修复 frontend/apps/admin/src/httpErrors.test.ts 或 navigation.test.ts 中的失败用例。" `
    -Action {
        Push-Location (Join-Path $RepoRoot "frontend\apps\admin")
        try {
            & node ".\node_modules\vitest\vitest.mjs" "run" "src/httpErrors.test.ts" "src/router/navigation.test.ts"
        } finally { Pop-Location }
    }

Invoke-Check -Name "Frontend Admin Typecheck (vue-tsc)" `
    -Hint "按 vue-tsc 输出修复 TypeScript 类型或模板契约错误。" `
    -Action {
        Push-Location (Join-Path $RepoRoot "frontend\apps\admin")
        try {
            & node ".\node_modules\vue-tsc\bin\vue-tsc.js" "--noEmit" "--skipLibCheck"
        } finally { Pop-Location }
    }

if ($Mode -eq "Full") {
    # 6. 前端生产构建
    Invoke-Check -Name "Frontend Admin Production Build (vite build)" `
        -Hint "排查 Vite 打包报错或循环依赖问题。" `
        -Action {
            Push-Location (Join-Path $RepoRoot "frontend\apps\admin")
            try {
                & node ".\node_modules\vite\bin\vite.js" "build"
            } finally { Pop-Location }
        }

    # 7. 后端架构、分层与包文档门禁
    Invoke-Check -Name "Backend Architecture & Package Docs Gate" `
        -Hint "按报错补齐 package-info.java 或修正 domain/application/adapter 依赖方向与命名落位。" `
        -Action {
            & mvn "-B" "-f" (Join-Path $RepoRoot "backend\pom.xml") "-pl" ":backend-architecture-tests" "-am" "test" `
                "-Dtest=ArchitectureRulesTest,PackageDocumentationTest,ServiceLayerBoundaryTest,TypePlacementRulesTest" `
                "-Dsurefire.failIfNoSpecifiedTests=false"
        }
}

if ($WithDb) {
    # 8. 后端实库全表主键与四审计列门禁
    Invoke-Check -Name "Backend Global Record Audit Gate (Testcontainers MySQL)" `
        -Hint "确保本机 Docker 运行，并确认所有新建自有表包含单列 id 主键、适用 tenant_id 及四审计列中文注释。" `
        -Action {
            & mvn "-B" "-f" (Join-Path $RepoRoot "backend\pom.xml") "-pl" "applications/monolith-app" "-am" "test" `
                "-Dtest=GlobalRecordAuditTest#ownedTablesHaveAllFourColumns+ownedTablesHaveSingleIdPrimaryKey" `
                "-Dsurefire.failIfNoSpecifiedTests=false"
        }
}

Write-Host ""
Write-Host "================ 体检汇总 ($Mode) ================" -ForegroundColor Cyan
$Results | Format-Table -AutoSize

$failed = @($Results | Where-Object { $_.Status -ne "PASS" })
if ($failed.Count -gt 0) {
    Write-Host ("体检未通过：共 {0} 项失败。请按上方修复指引修正后重跑。" -f $failed.Count) -ForegroundColor Red
    exit 1
}

Write-Host ("体检全部通过：共 {0} 项检查均返回 PASS。" -f $Results.Count) -ForegroundColor Green
exit 0
