/**
 * 人 + AI 协作防绕过静态门禁（AI Guardrails）：
 * 自动检查工作区/分支差异中是否出现常见的 AI 绕过门禁或破坏架构红线的改动：
 * 1. 篡改或删除已提交的历史 Flyway 迁移脚本（V*__*.sql）；
 * 2. 扩张门禁基线或例外清单（access-build-baseline.txt / access-build-reviewed.tsv / operation-ui-exclusions.json）；
 * 3. 在测试代码中新增跳过标记（@Disabled / it.skip / describe.skip / test.skip）；
 * 4. 在 frontend/apps/admin/src/api/ 中重新手写 /bff/csrf（必须使用 http.mutate()）；
 * 5. 在 frontend/modules/ 领域包中直接导入宿主内部路径 @/；
 * 6. 新增 Java 源码包或测试包缺少 package-info.java；
 * 7. 在业务/页面 .vue 中绕开 ManagedDialog 新增裸 <el-dialog> 或 <el-drawer>；
 * 8. 在业务/页面 .vue 中绕开 ManagementTable / VxeTable 新增裸 <el-table>；
 * 9. 在业务/页面 .vue 中新增硬编码双语判断 locale.value.startsWith('zh')（应统一使用 zh-CN.yaml / en.yaml）。
 *
 * 用法：
 *   node scripts/check-ai-guardrails.mjs [--base <git-ref>] [--allow-exclusions]
 */
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(scriptDir, "..");

const args = process.argv.slice(2);
let baseRef = "";
let allowExclusions = false;
for (let i = 0; i < args.length; i++) {
  if (args[i] === "--base" && args[i + 1]) {
    baseRef = args[++i];
  } else if (args[i] === "--allow-exclusions") {
    allowExclusions = true;
  }
}

function git(gitArgs) {
  return execFileSync("git", ["-C", repoRoot, ...gitArgs], {
    encoding: "utf8",
    maxBuffer: 20 * 1024 * 1024
  });
}

/** 收集待检文件状态（A/M/D/R）及统一差异文本。 */
function collectChanges() {
  const entries = [];
  if (baseRef) {
    const raw = git(["diff", "--name-status", `${baseRef}...HEAD`]).trim();
    for (const line of raw ? raw.split(/\r?\n/) : []) {
      const parts = line.split("\t");
      const status = parts[0];
      const file = (parts[2] ?? parts[1] ?? "").replace(/\\/g, "/");
      if (file) entries.push({ status, file, untracked: false });
    }
    const diffText = git(["diff", "--unified=0", `${baseRef}...HEAD`]);
    return { entries, diffText };
  }

  const rawStatus = git(["status", "--porcelain", "-uall"]).trimEnd();
  for (const line of rawStatus ? rawStatus.split(/\r?\n/) : []) {
    if (!line.trim()) continue;
    const code = line.slice(0, 2);
    let file = line.slice(3).trim();
    if (file.startsWith('"') && file.endsWith('"')) {
      file = file.slice(1, -1);
    }
    if (file.includes(" -> ")) file = file.split(" -> ").pop();
    file = file.replace(/\\/g, "/");
    entries.push({
      status: code.trim(),
      file,
      untracked: code === "??"
    });
  }
  const stagedDiff = git(["diff", "--cached", "--unified=0"]);
  const unstagedDiff = git(["diff", "--unified=0"]);
  return { entries, diffText: `${stagedDiff}\n${unstagedDiff}` };
}

/** 将 unified diff 按文件解析为新增行列表（不含 `+++` 头行）。 */
function parseAddedLinesByFile(diffText) {
  const map = new Map();
  let currentFile = null;
  for (const line of diffText.split(/\r?\n/)) {
    if (line.startsWith("+++ b/")) {
      currentFile = line.slice(6).replace(/\\/g, "/");
      if (!map.has(currentFile)) map.set(currentFile, []);
      continue;
    }
    if (!currentFile) continue;
    if (line.startsWith("+") && !line.startsWith("+++")) {
      map.get(currentFile).push(line.slice(1));
    }
  }
  return map;
}

const { entries, diffText } = collectChanges();
const addedLinesByFile = parseAddedLinesByFile(diffText);

// 对于未跟踪新文件，也将其全文纳入新增行扫描
for (const entry of entries) {
  if (!entry.untracked) continue;
  const fullPath = path.join(repoRoot, entry.file);
  if (fs.existsSync(fullPath) && fs.statSync(fullPath).isFile()) {
    const ext = path.extname(entry.file).toLowerCase();
    if ([".java", ".ts", ".tsx", ".vue", ".js", ".mjs", ".sql", ".xml", ".json", ".yaml", ".yml"].includes(ext)) {
      addedLinesByFile.set(entry.file, fs.readFileSync(fullPath, "utf8").split(/\r?\n/));
    }
  }
}

const violations = [];

// 规则 1：禁止修改或删除已提交的历史 Flyway SQL 迁移
for (const { status, file, untracked } of entries) {
  if (untracked) continue;
  if (/\/db\/migration\/V\d+__.*\.sql$/i.test(file) && !status.startsWith("A")) {
    violations.push(`[Flyway 历史迁移不可改] ${status} ${file} — 请新建递增版本迁移，禁止修改或删除历史迁移。`);
  }
}

// 规则 2：禁止无审批扩张门禁基线或例外清单
// 说明：operation-ui-exclusions.json 允许对既有按钮做原地文案/国际化迁移（条数不得增加，且新增键的 [file,tag,click,submit,confirm] 必须精确匹配某条被替换的旧键），其余基线一律禁止新增行。
const strictProtectedLists = new Set([
  "scripts/access-build-baseline.txt",
  "scripts/access-build-reviewed.tsv"
]);
if (!allowExclusions) {
  for (const file of strictProtectedLists) {
    const added = addedLinesByFile.get(file);
    if (added && added.length > 0) {
      violations.push(
        `[门禁基线/例外扩张] ${file} 新增 ${added.length} 行 — 禁止靠扩大例外清单骗过门禁；若确经架构评审批准，请显式传入 --allow-exclusions。`
      );
    }
  }
  const opExclFile = "frontend/scripts/operation-ui-exclusions.json";
  const opExclAdded = addedLinesByFile.get(opExclFile);
  if (opExclAdded && opExclAdded.length > 0) {
    try {
      const refForBase = baseRef || "HEAD";
      const baseList = JSON.parse(git(["show", `${refForBase}:${opExclFile}`]));
      const currList = JSON.parse(fs.readFileSync(path.join(repoRoot, opExclFile), "utf8"));
      const normKey = raw => JSON.stringify(JSON.parse(raw).map(v => (typeof v === "string" ? v.replaceAll("\r\n", "\n") : v)));
      const identityOf = raw => JSON.stringify(JSON.parse(raw).slice(0, 5).map(v => (typeof v === "string" ? v.replaceAll("\r\n", "\n") : v)));
      const baseKeys = new Set(baseList.map(item => normKey(item.key)));
      const currKeys = new Set(currList.map(item => normKey(item.key)));
      const removedIdentities = new Map();
      for (const item of baseList) {
        const k = normKey(item.key);
        if (!currKeys.has(k)) {
          const id = identityOf(item.key);
          removedIdentities.set(id, (removedIdentities.get(id) || 0) + 1);
        }
      }
      const unapprovedAdds = [];
      for (const item of currList) {
        const k = normKey(item.key);
        if (!baseKeys.has(k)) {
          const id = identityOf(item.key);
          const remaining = removedIdentities.get(id) || 0;
          if (remaining > 0) {
            removedIdentities.set(id, remaining - 1);
          } else {
            unapprovedAdds.push(item.key);
          }
        }
      }
      if (currList.length > baseList.length || unapprovedAdds.length > 0) {
        violations.push(
          `[门禁基线/例外扩张] ${opExclFile} 存在未批准新增例外（旧 ${baseList.length} 条 -> 新 ${currList.length} 条，非原地文案替换 ${unapprovedAdds.length} 条）— 禁止靠扩大例外清单骗过门禁；若确经架构评审批准，请显式传入 --allow-exclusions。`
        );
      }
    } catch (err) {
      violations.push(
        `[门禁基线/例外扩张] ${opExclFile} 无法校验原地替换语义（${err instanceof Error ? err.message : String(err)}）— 请恢复或显式传入 --allow-exclusions。`
      );
    }
  }
}

// 规则 3：禁止测试代码中新增跳过或禁用标记
const skipPattern = /(^|\W)(@Disabled\b|(?:it|test|describe)\.skip\s*\(|xit\s*\(|xdescribe\s*\()/;
for (const [file, lines] of addedLinesByFile.entries()) {
  const isTestFile =
    /\/src\/test\//.test(file) || /\.(test|spec)\.(ts|tsx|js|mjs)$/.test(file);
  if (!isTestFile) continue;
  for (const line of lines) {
    if (skipPattern.test(line)) {
      violations.push(`[禁止跳过测试] ${file} 新增跳过标记：${line.trim()}`);
    }
  }
}

// 规则 4：frontend/apps/admin/src/api/ 禁止重新手写 /bff/csrf
for (const [file, lines] of addedLinesByFile.entries()) {
  if (!/^frontend\/apps\/admin\/src\/api\/.+\.ts$/.test(file)) continue;
  for (const line of lines) {
    if (line.includes("/bff/csrf")) {
      violations.push(
        `[禁止重复手写 CSRF] ${file} 直接引用了 /bff/csrf — 请统一使用 @/utils/http 的 http.mutate()。`
      );
    }
  }
}

// 规则 5：frontend/modules/ 领域包禁止导入宿主内部路径 @/
const hostImportPattern = /(?:from\s+["']@\/|import\s*\(\s*["']@\/)/;
for (const [file, lines] of addedLinesByFile.entries()) {
  if (!/^frontend\/modules\/.+\.(ts|tsx|vue|js|mjs)$/.test(file)) continue;
  for (const line of lines) {
    if (hostImportPattern.test(line)) {
      violations.push(
        `[领域包跨层依赖宿主] ${file} 导入了宿主内部路径 @/：${line.trim()} — 请改为通过 Props / API 契约注入。`
      );
    }
  }
}

// 规则 6：新增 Java 文件所在目录必须存在 package-info.java
const checkedJavaDirs = new Set();
for (const { file, status } of entries) {
  if (status === "D") continue;
  if (!/^backend\/(services|applications|building-blocks)\/.+\/src\/(main|test)\/java\/.+\.java$/.test(file)) {
    continue;
  }
  const dir = path.dirname(file);
  if (checkedJavaDirs.has(dir)) continue;
  checkedJavaDirs.add(dir);
  const pkgInfo = path.join(repoRoot, dir, "package-info.java");
  if (!fs.existsSync(pkgInfo)) {
    violations.push(`[缺少包说明] ${dir} 缺少 package-info.java — 每个自有 Java 源码包与测试包必须维护中文包说明。`);
  }
}

// 规则 7–9：前端业务页面防重复造轮子（仅检查新增行，不误伤存量历史文件）
const isBusinessVue = file =>
  /^frontend\/(modules|apps\/admin\/src\/views)\/.+\.vue$/.test(file);
for (const [file, lines] of addedLinesByFile.entries()) {
  if (!isBusinessVue(file)) continue;
  for (const line of lines) {
    if (/<el-(?:dialog|drawer)\b/i.test(line)) {
      violations.push(
        `[禁止裸弹框/业务抽屉] ${file} 新增 ${line.trim()} — 请复用 @appnexus/ui 的 ManagedDialog（全站禁止业务抽屉与裸 el-dialog）。`
      );
    }
    if (/<el-table\b/i.test(line)) {
      violations.push(
        `[禁止新建 el-table] ${file} 新增 ${line.trim()} — 请复用 @appnexus/ui 的 ManagementTable 或 VxeTable。`
      );
    }
    if (/locale\.value\.startsWith\s*\(\s*["']zh["']\s*\)/.test(line)) {
      violations.push(
        `[禁止硬编码双语分支] ${file} 新增 ${line.trim()} — 请将文案写入 zh-CN.yaml 与 en.yaml 并使用 useI18n() 的 t(...)。`
      );
    }
  }
}

if (violations.length) {
  console.error(`AI 防绕过门禁发现 ${violations.length} 项违规：`);
  for (const item of violations) console.error("  - " + item);
  process.exit(1);
}

console.log(`AI 防绕过门禁通过：已核查 ${entries.length} 个变更文件，0 项红线违规。`);
