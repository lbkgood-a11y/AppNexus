/** 从正式后端的明确错误调用点生成只读目录。动态表达式由领域代码登记。 */
import { readFileSync, readdirSync, mkdirSync, writeFileSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../", import.meta.url));
const target = join(root, "backend/services/platform-service/configuration/src/main/resources/appnexus/error-catalog.tsv");
const advice = readFileSync(join(root,
  "backend/applications/monolith-app/src/main/java/com/appnexus/platform/bootstrap/error/AppExceptionAdvice.java"), "utf8");
const kinds = new Map();
for (const match of advice.matchAll(/case ([A-Z_, ]+) -> ([45]\d\d);/g)) {
  for (const kind of match[1].split(",").map(value => value.trim())) kinds.set(kind, Number(match[2]));
}
const statuses = { BAD_REQUEST: 400, UNAUTHORIZED: 401, FORBIDDEN: 403, NOT_FOUND: 404, METHOD_NOT_ALLOWED: 405,
  CONFLICT: 409, GONE: 410, PAYLOAD_TOO_LARGE: 413, UNSUPPORTED_MEDIA_TYPE: 415, UNPROCESSABLE_ENTITY: 422,
  UNPROCESSABLE_CONTENT: 422, TOO_MANY_REQUESTS: 429, INTERNAL_SERVER_ERROR: 500, BAD_GATEWAY: 502,
  SERVICE_UNAVAILABLE: 503, GATEWAY_TIMEOUT: 504 };
const category = {400:"INVALID_REQUEST",401:"AUTHENTICATION_REQUIRED",403:"ACCESS_DENIED",404:"RESOURCE_UNAVAILABLE",
  409:"CONFLICT",422:"BUSINESS_REJECTED",429:"RATE_LIMITED",500:"SYSTEM_FAILURE",503:"DEPENDENCY_UNAVAILABLE"};

function* files(path) {
  for (const item of readdirSync(path, { withFileTypes: true })) {
    if (item.isDirectory() && !["target", "test", "poc-app"].includes(item.name)) yield* files(join(path, item.name));
    if (item.isFile() && item.name.endsWith(".java")) yield join(path, item.name);
  }
}

function moduleKey(path) {
  const parts = relative(root, path).split(/[\\/]/);
  if (parts[1] === "services" && parts[2] === "platform-service") return parts[3] === "adapters" ? "platform-" + parts[4] : "platform-" + parts[3];
  return parts[2];
}

const rows = new Map();
function record(module, code, status, kind, parameters = null) {
  if (!status && !code.includes("_")) return;
  const key = [module, code, status ?? "", kind ?? "", parameters?.join(",") ?? "?"].join("\t");
  rows.set(key, key);
}

const code = '"([A-Z][A-Z0-9_]+)"';
const status = '(?:HttpStatus\\.)?([A-Z_]+|[45]\\d\\d)';
const forward = new RegExp('(?:new (?:[\\w.]*\\.)?Rejection|(?:[\\w.]*\\.)?(?:problem|reject|write|denied|response|failure|fail))\\s*\\(\\s*(?:response\\s*,\\s*)?' + status + '\\s*,\\s*' + code, "g");
const reverse = new RegExp('(?:new (?:[\\w.]*\\.)?(?:WorkflowRejection|PrintRejection|Rejection)|\\b(?:fail|problem))\\s*\\(\\s*' + code + '\\s*,\\s*' + status, "g");
const definition = new RegExp('new AppException\\.Definition\\(\\s*' + code + '\\s*,\\s*AppException\\.Kind\\.([A-Z_]+)\\s*,\\s*Map\\.of\\(([^)]*)\\)', "g");
const property = new RegExp('(?:setProperty|put)\\(\\s*"code"\\s*,\\s*' + code, "g");

for (const file of files(join(root, "backend"))) {
  const module = moduleKey(file);
  const source = readFileSync(file, "utf8");
  const explicit = new Set();
  for (const [, error, kind, map] of source.matchAll(definition)) {
    const parameters = [...map.matchAll(/"([A-Za-z][A-Za-z0-9]*)"\s*,\s*([\w.]+)\.class/g)]
      .map(([, name, type]) => name + ":" + type).sort();
    record(module, error, kinds.get(kind), kind, parameters);
    explicit.add(error);
  }
  for (const [pattern, reversed] of [[forward,false],[reverse,true]]) {
    for (const [, left, right] of source.matchAll(pattern)) {
      const [error, token] = reversed ? [left,right] : [right,left];
      const numeric = Number(token) || statuses[token];
      if (numeric && numeric >= 400 && numeric <= 599) {
        record(module,error,numeric,category[numeric]);
        explicit.add(error);
      }
    }
  }
  if (file.endsWith("ErrorMessageService.java")) {
    for (const [, error, ownerModule, value] of source.matchAll(/plain\("([A-Z_]+)",\s*"[^"]+",\s*"([a-z-]+)",\s*([45]\d\d),/g)) {
      const status = Number(value);
      record(ownerModule,error,status,category[status],[]);
    }
  }
  if (file.endsWith("DataContract.java")) {
    for (const [, error] of source.matchAll(/new Violation\([^,]+,\s*"([A-Z_]+)"\)/g)) {
      record(module,error,400,"INVALID_REQUEST",[]);
    }
  }
  for (const [, error] of source.matchAll(property)) if (!explicit.has(error)) record(module,error);
  if (file.endsWith("ApplicationErrorController.java")) {
    for (const [, value, error] of source.matchAll(/case ([45]\d\d) -> "([A-Z_]+)";/g)) {
      record(module,error,Number(value),category[Number(value)],[]);
    }
    record(module,"HTTP_SYSTEM_FAILURE",null,"SYSTEM_FAILURE",[]);
    record(module,"HTTP_REQUEST_REJECTED",null,"INVALID_REQUEST",[]);
  }
}

const output = "# module\tcode\tstatus\tcategory\tparameters\n" + [...rows.keys()].sort().join("\n") + "\n";
if (process.argv.includes("--check")) {
  if (readFileSync(target, "utf8").replaceAll("\r\n", "\n") !== output) {
    console.error("错误目录投影已过期。执行 node scripts/generate-error-catalog.mjs");
    process.exitCode = 1;
  }
} else {
  mkdirSync(dirname(target), { recursive: true });
  writeFileSync(target, output);
}
console.log(`错误目录包含 ${new Set([...rows.keys()].map(row => row.split("\t")[1])).size} 个错误码，${rows.size} 条模块映射。`);
