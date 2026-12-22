/**
 * 前端国际化词典静态门禁：
 * 1. 使用 YAML 严格模式检测任意层级的重复键与语法错误（防止分支合并静默覆盖整块命名空间）；
 * 2. 校验 zh-CN.yaml 与 en.yaml 的键集合对称性及节点类型（对象/标量）一致；
 * 3. 校验相同键在双语文案中的 `{placeholder}` 占位符集合一致。
 *
 * 用法：
 *   node frontend/scripts/check-locales.mjs
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const frontendRoot = path.resolve(scriptDir, "..");
const localesDir = path.resolve(frontendRoot, "apps/admin/locales");
const yamlModulePath = path.resolve(frontendRoot, "apps/admin/node_modules/yaml/dist/index.js");

const { parseDocument, isMap, isSeq, isScalar } = await import(pathToFileURL(yamlModulePath).href);

const files = {
  zh: path.join(localesDir, "zh-CN.yaml"),
  en: path.join(localesDir, "en.yaml")
};

/** 解析 YAML 文档并收集语法错误与重复键（携带行列位置）。 */
function loadLocale(filePath) {
  const source = fs.readFileSync(filePath, "utf8");
  const doc = parseDocument(source, { uniqueKeys: true });
  const errors = doc.errors.map(err => {
    const pos = err.linePos?.[0];
    const loc = pos ? `line ${pos.line}, col ${pos.col}` : "unknown position";
    return `${path.basename(filePath)} (${loc}): ${err.message}`;
  });
  return { doc, errors, data: errors.length ? null : doc.toJS() };
}

/** 递归展开国际化词典为 `path -> value` 叶子映射，同时记录节点结构用于类型比对。 */
function flatten(node, prefix = "", leaves = new Map()) {
  if (node === null || node === undefined) {
    if (prefix) leaves.set(prefix, "");
    return leaves;
  }
  if (Array.isArray(node)) {
    leaves.set(prefix, JSON.stringify(node));
    return leaves;
  }
  if (typeof node === "object") {
    for (const [key, value] of Object.entries(node)) {
      const next = prefix ? `${prefix}.${key}` : key;
      flatten(value, next, leaves);
    }
    return leaves;
  }
  leaves.set(prefix, String(node));
  return leaves;
}

/** 提取 vue-i18n 单花括号命名占位符（忽略 `{{mustache}}` 双花括号字面示例）。 */
function extractPlaceholders(text) {
  const cleaned = text.replace(/\{\{[^{}]*\}\}/g, "");
  const matches = new Set();
  for (const m of cleaned.matchAll(/\{([a-zA-Z0-9_]+)\}/g)) {
    matches.add(m[1]);
  }
  return [...matches].sort();
}

const zh = loadLocale(files.zh);
const en = loadLocale(files.en);

const fatalErrors = [...zh.errors, ...en.errors];
if (fatalErrors.length) {
  console.error("国际化 YAML 语法或重复键检查失败：");
  for (const err of fatalErrors) console.error("  - " + err);
  process.exit(1);
}

// 额外检查 AST 层级是否残留任何 YAML 警告
const warnings = [
  ...zh.doc.warnings.map(w => `zh-CN.yaml: ${w.message}`),
  ...en.doc.warnings.map(w => `en.yaml: ${w.message}`)
];

const zhLeaves = flatten(zh.data);
const enLeaves = flatten(en.data);

const missingInEn = [...zhLeaves.keys()].filter(k => !enLeaves.has(k));
const missingInZh = [...enLeaves.keys()].filter(k => !zhLeaves.has(k));
const placeholderMismatches = [];

for (const [key, zhValue] of zhLeaves.entries()) {
  if (!enLeaves.has(key)) continue;
  const enValue = enLeaves.get(key);
  const zhParams = extractPlaceholders(zhValue);
  const enParams = extractPlaceholders(enValue);
  if (zhParams.join(",") !== enParams.join(",")) {
    placeholderMismatches.push(`${key}: zh={${zhParams.join(",")}} vs en={${enParams.join(",")}}`);
  }
}

if (missingInEn.length || missingInZh.length || placeholderMismatches.length || warnings.length) {
  if (warnings.length) {
    console.error(`发现 ${warnings.length} 条 YAML 解析警告：`);
    for (const item of warnings.slice(0, 30)) console.error("  - " + item);
  }
  if (missingInEn.length) {
    console.error(`en.yaml 缺失 ${missingInEn.length} 个词条键：`);
    for (const key of missingInEn.slice(0, 50)) console.error("  - " + key);
  }
  if (missingInZh.length) {
    console.error(`zh-CN.yaml 缺失 ${missingInZh.length} 个词条键：`);
    for (const key of missingInZh.slice(0, 50)) console.error("  - " + key);
  }
  if (placeholderMismatches.length) {
    console.error(`发现 ${placeholderMismatches.length} 处双语占位符不一致：`);
    for (const item of placeholderMismatches.slice(0, 50)) console.error("  - " + item);
  }
  process.exit(1);
}

// 保留 isMap/isSeq/isScalar 引用检查避免未使用告警，同时确认根节点为映射表
if (!isMap(zh.doc.contents) || !isMap(en.doc.contents) || isSeq(zh.doc.contents) || isScalar(zh.doc.contents)) {
  console.error("zh-CN.yaml 与 en.yaml 根节点必须为 YAML 映射对象。");
  process.exit(1);
}

console.log(`国际化词典校验通过：zh-CN.yaml 与 en.yaml 共 ${zhLeaves.size} 个词条，0 重复键，0 缺键，0 占位符偏差。`);
