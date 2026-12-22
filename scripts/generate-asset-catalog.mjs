/**
 * 可复用资产索引自动生成器（AI 共驾资产感知层）。
 *
 * 自动扫描仓库真实源码，生成面向人工与 AI 的可复用资产清单：
 * 1. 前端公共 UI 组件与布局模板（@appnexus/ui）及宿主统一 HTTP/错误底座（@/utils/http）；
 * 2. 前端业务模块公开导出组件与类型入口（frontend/modules/*\/package.json）；
 * 3. 后端跨模块公开接口（backend/services/**\/api/** 与 platform-service 根公开接口）。
 *
 * 用法：
 *   node scripts/generate-asset-catalog.mjs          # 重新生成 docs/development/可复用资产索引.md 与 .json
 *   node scripts/generate-asset-catalog.mjs --check  # 门禁校验：若与源码扫描结果不一致则退出 1
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(scriptDir, "..");
const checkOnly = process.argv.includes("--check");

const mdOutPath = path.join(repoRoot, "docs/development/可复用资产索引.md");
const jsonOutPath = path.join(repoRoot, "docs/development/可复用资产索引.json");

/** 从源码提取首个文档注释摘要（单行纯文本，避免过长或换行破坏表格）。 */
function extractLeadingDoc(source, anchorIndex = 0) {
  const before = anchorIndex > 0 ? source.slice(Math.max(0, anchorIndex - 800), anchorIndex) : source.slice(0, 800);
  const matches = [...before.matchAll(/\/\*\*([\s\S]*?)\*\//g)];
  const raw = anchorIndex > 0 ? matches.at(-1)?.[1] : matches[0]?.[1];
  if (!raw) return "";
  const lines = raw
    .split(/\r?\n/)
    .map(l => l.replace(/^\s*\*\s?/, "").trim())
    .filter(l => l && !l.startsWith("@") && !l.startsWith("{@"));
  return (lines[0] ?? "").replace(/\|/g, "\\|").slice(0, 120);
}

/** 扫描 frontend/infra/ui/src/index.ts 提取全部公开 UI 组件与工具导出。 */
function scanFrontendUi() {
  const indexPath = path.join(repoRoot, "frontend/infra/ui/src/index.ts");
  const source = fs.readFileSync(indexPath, "utf8");
  const items = [];
  for (const m of source.matchAll(/export\s+\{\s*default\s+as\s+(\w+)\s*\}\s+from\s+["'](.+?)["']/g)) {
    const [, name, rel] = m;
    const target = path.resolve(path.dirname(indexPath), rel);
    const fileText = fs.existsSync(target) ? fs.readFileSync(target, "utf8") : "";
    const kind = rel.includes("/templates/") ? "layout-template" : "ui-component";
    items.push({
      name,
      package: "@appnexus/ui",
      importPath: "@appnexus/ui",
      kind,
      source: path.relative(repoRoot, target).replace(/\\/g, "/"),
      summary: extractLeadingDoc(fileText)
    });
  }
  for (const m of source.matchAll(/export\s+\{\s*([^}]+)\s*\}\s+from\s+["'](.+?)["']/g)) {
    if (m[1].includes("default as")) continue;
    const names = m[1]
      .split(",")
      .map(s => s.trim())
      .filter(s => s && !s.startsWith("type "));
    const rel = m[2];
    for (const name of names) {
      items.push({
        name,
        package: "@appnexus/ui",
        importPath: "@appnexus/ui",
        kind: rel === "vxe-table" ? "ui-component" : "ui-helper",
        source: rel.startsWith(".") ? path.relative(repoRoot, path.resolve(path.dirname(indexPath), rel)).replace(/\\/g, "/") : rel,
        summary: rel === "vxe-table" ? "全站统一表格底层组件（经 @appnexus/ui 公开）" : ""
      });
    }
  }
  for (const m of source.matchAll(/export\s+function\s+(\w+)\s*\(/g)) {
    items.push({
      name: m[1],
      package: "@appnexus/ui",
      importPath: "@appnexus/ui",
      kind: "ui-helper",
      source: "frontend/infra/ui/src/index.ts",
      summary: extractLeadingDoc(source, m.index)
    });
  }
  items.sort((a, b) => a.kind.localeCompare(b.kind) || a.name.localeCompare(b.name));
  return items;
}

/** 扫描宿主统一 HTTP 写底座与错误解析导出。 */
function scanFrontendHttp() {
  const httpPath = path.join(repoRoot, "frontend/apps/admin/src/utils/http/index.ts");
  const source = fs.readFileSync(httpPath, "utf8");
  const names = [];
  for (const m of source.matchAll(/export\s+(?:async\s+)?(?:function|const)\s+(\w+)/g)) {
    names.push({
      name: m[1],
      importPath: "@/utils/http",
      source: "frontend/apps/admin/src/utils/http/index.ts",
      summary: extractLeadingDoc(source, m.index)
    });
  }
  names.sort((a, b) => a.name.localeCompare(b.name));
  return names;
}

/** 扫描 frontend/modules/*\/package.json 的公开 exports（区分业务组件 .vue 与类型/API .ts）。 */
function scanFrontendModules() {
  const modulesDir = path.join(repoRoot, "frontend/modules");
  const items = [];
  for (const dir of fs.readdirSync(modulesDir, { withFileTypes: true })) {
    if (!dir.isDirectory()) continue;
    const pkgPath = path.join(modulesDir, dir.name, "package.json");
    if (!fs.existsSync(pkgPath)) continue;
    const pkg = JSON.parse(fs.readFileSync(pkgPath, "utf8"));
    const exportsMap = pkg.exports ?? {};
    for (const [subpath, targetRel] of Object.entries(exportsMap)) {
      if (typeof targetRel !== "string") continue;
      const fullTarget = path.resolve(modulesDir, dir.name, targetRel);
      const importPath = subpath === "." ? pkg.name : `${pkg.name}/${subpath.replace(/^\.\//, "")}`;
      const fileText = fs.existsSync(fullTarget) ? fs.readFileSync(fullTarget, "utf8") : "";
      items.push({
        package: pkg.name,
        importPath,
        kind: targetRel.endsWith(".vue") ? "business-component" : "module-contract",
        source: path.relative(repoRoot, fullTarget).replace(/\\/g, "/"),
        summary: extractLeadingDoc(fileText)
      });
    }
  }
  items.sort((a, b) => a.importPath.localeCompare(b.importPath));
  return items;
}

/** 扫描后端跨模块公开 Java interface（平台公开根包与各业务服务 api 包）。 */
function scanBackendPublicInterfaces() {
  const servicesDir = path.join(repoRoot, "backend/services");
  const items = [];

  function walk(dir) {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      if (["target", "node_modules", ".git"].includes(entry.name)) continue;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        walk(full);
        continue;
      }
      if (!entry.name.endsWith(".java") || entry.name === "package-info.java") continue;
      const rel = path.relative(repoRoot, full).replace(/\\/g, "/");
      if (!rel.includes("/src/main/java/")) continue;

      const isBusinessApi = /\/src\/main\/java\/com\/appnexus\/[^/]+(?:\/[^/]+)?\/api\//.test(rel);
      const isPlatformPublicRoot =
        /^backend\/services\/platform-service\/(identity|tenant|authorization|configuration|audit|business-object)\/src\/main\/java\/com\/appnexus\/platform\/[^/]+\/[^/]+\.java$/.test(
          rel
        );
      if (!isBusinessApi && !isPlatformPublicRoot) continue;

      const source = fs.readFileSync(full, "utf8");
      const ifaceMatch = /public\s+(?:sealed\s+)?interface\s+(\w+)/.exec(source);
      if (!ifaceMatch) continue;
      const pkgMatch = /^package\s+([\w.]+);/m.exec(source);
      const serviceMatch = /^backend\/services\/([^/]+(?:\/[^/]+)?)\/src\//.exec(rel);
      items.push({
        service: serviceMatch ? serviceMatch[1] : "unknown",
        category: isPlatformPublicRoot ? "platform-public-api" : "business-public-api",
        name: ifaceMatch[1],
        fqcn: `${pkgMatch ? pkgMatch[1] : ""}.${ifaceMatch[1]}`,
        source: rel,
        summary: extractLeadingDoc(source, ifaceMatch.index)
      });
    }
  }
  walk(servicesDir);
  items.sort((a, b) => a.service.localeCompare(b.service) || a.fqcn.localeCompare(b.fqcn));
  return items;
}

const catalog = {
  generator: "scripts/generate-asset-catalog.mjs",
  frontendUi: scanFrontendUi(),
  frontendHttp: scanFrontendHttp(),
  frontendModules: scanFrontendModules(),
  backendPublicApis: scanBackendPublicInterfaces()
};

function renderMarkdown(data) {
  const lines = [];
  lines.push("# 可复用资产索引（自动生成）");
  lines.push("");
  lines.push("> 本文件由 `node scripts/generate-asset-catalog.mjs` 从仓库源码自动扫描生成，请勿手工修改。");
  lines.push("> **人 + AI 编码前必须先查本表**：优先复用已存在的前端 UI 组件、业务模块组件、统一 HTTP 底座及后端公开接口，避免重复造轮子。");
  lines.push("");

  lines.push("## 一、前端基础 UI 组件与布局模板（`@appnexus/ui`）");
  lines.push("");
  lines.push("| 导出名 | 分类 | 说明 | 源码 |");
  lines.push("|---|---|---|---|");
  for (const item of data.frontendUi) {
    lines.push(`| \`${item.name}\` | ${item.kind} | ${item.summary || "—"} | \`${item.source}\` |`);
  }
  lines.push("");

  lines.push("## 二、前端统一 HTTP 写底座与错误解析（`@/utils/http`）");
  lines.push("");
  lines.push("> 宿主 `frontend/apps/admin/src/api/*.ts` 所有写操作必须复用 `http.mutate()`，禁止各自请求 `/bff/csrf`。");
  lines.push("");
  lines.push("| 导出名 | 导入路径 | 说明 |");
  lines.push("|---|---|---|");
  for (const item of data.frontendHttp) {
    lines.push(`| \`${item.name}\` | \`${item.importPath}\` | ${item.summary || "—"} |`);
  }
  lines.push("");

  lines.push("## 三、前端业务模块公开组件与契约（`@appnexus/*`）");
  lines.push("");
  lines.push("| 导入入口 | 分类 | 说明 | 源码 |");
  lines.push("|---|---|---|---|");
  for (const item of data.frontendModules) {
    lines.push(`| \`${item.importPath}\` | ${item.kind} | ${item.summary || "—"} | \`${item.source}\` |`);
  }
  lines.push("");

  lines.push("## 四、后端跨模块公开接口（Platform & Business API）");
  lines.push("");
  lines.push("> 跨业务上下文协作只能依赖以下公开接口或 `backend/contracts`，禁止跨模块注入内部 `Service`/`Mapper` 或直读他表。");
  lines.push("");
  lines.push("| 所属模块 | 接口名 | 全限定名 | 说明 |");
  lines.push("|---|---|---|---|");
  for (const item of data.backendPublicApis) {
    lines.push(`| \`${item.service}\` | \`${item.name}\` | \`${item.fqcn}\` | ${item.summary || "—"} |`);
  }
  lines.push("");
  return lines.join("\n");
}

const nextJson = JSON.stringify(catalog, null, 2) + "\n";
const nextMd = renderMarkdown(catalog);

if (checkOnly) {
  const curJson = fs.existsSync(jsonOutPath) ? fs.readFileSync(jsonOutPath, "utf8").replace(/\r\n/g, "\n") : "";
  const curMd = fs.existsSync(mdOutPath) ? fs.readFileSync(mdOutPath, "utf8").replace(/\r\n/g, "\n") : "";
  if (curJson !== nextJson || curMd !== nextMd) {
    console.error("可复用资产索引与当前源码不一致！请运行 `node scripts/generate-asset-catalog.mjs` 更新并一并提交。");
    process.exit(1);
  }
  console.log(
    `可复用资产索引校验通过：UI ${catalog.frontendUi.length} 项、HTTP ${catalog.frontendHttp.length} 项、前端业务导出 ${catalog.frontendModules.length} 项、后端公开接口 ${catalog.backendPublicApis.length} 项。`
  );
  process.exit(0);
}

fs.writeFileSync(jsonOutPath, nextJson, "utf8");
fs.writeFileSync(mdOutPath, nextMd, "utf8");
console.log(
  `已生成可复用资产索引：UI ${catalog.frontendUi.length} 项、HTTP ${catalog.frontendHttp.length} 项、前端业务导出 ${catalog.frontendModules.length} 项、后端公开接口 ${catalog.backendPublicApis.length} 项。`
);
