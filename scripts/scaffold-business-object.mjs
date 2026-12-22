/**
 * AppNexus 业务对象合规脚手架生成器（人 + AI 协作标准起点）。
 *
 * 按仓库强制规范（六边形分包、全包中文 package-info.java、单列 id + tenant_id + 四审计列 SQL、
 * BusinessObjects.Provider + ObjectFieldRoutes.Provider + *.fields.xml、前端零 @/ 领域模块、
 * 统一 http.mutate() API 适配与双语词条片段）一键生成最小合规骨架。
 *
 * 用法示例：
 *   node scripts/scaffold-business-object.mjs \
 *     --kind TRANSACTION \
 *     --service supply-chain-service/procurement \
 *     --basePackage com.appnexus.supplychain.procurement \
 *     --module supply-chain \
 *     --feature requisition \
 *     --object PurchaseRequisition \
 *     --table pr_purchase_requisition \
 *     --nameZh 采购申请单 \
 *     --nameEn "Purchase requisition" \
 *     --route /api/supply-chain/purchase-requisitions \
 *     --pagePath /supply-chain/purchase-requisitions \
 *     [--migration V275] [--out <输出根目录>] [--dry-run] [--force]
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(scriptDir, "..");

function parseArgs(argv) {
  const opts = {};
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i];
    if (!token.startsWith("--")) continue;
    const key = token.slice(2);
    if (key === "dry-run" || key === "force" || key === "help") {
      opts[key] = true;
    } else if (i + 1 < argv.length) {
      opts[key] = argv[++i];
    }
  }
  return opts;
}

function toCamel(pascal) {
  return pascal.charAt(0).toLowerCase() + pascal.slice(1);
}

function toKebab(pascal) {
  return pascal.replace(/([a-z0-9])([A-Z])/g, "$1-$2").toLowerCase();
}

/** 扫描全仓 Flyway SQL 迁移目录，自动计算下一个递增版本号（如 V275）。 */
function detectNextMigrationVersion() {
  const servicesRoot = path.join(repoRoot, "backend");
  let maxVersion = 0;
  function walk(dir) {
    if (!fs.existsSync(dir)) return;
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      if (entry.name === "target" || entry.name === "node_modules" || entry.name === ".git") continue;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) walk(full);
      else if (entry.isFile()) {
        const match = /^V(\d+)__.*\.sql$/i.exec(entry.name);
        if (match) maxVersion = Math.max(maxVersion, Number(match[1]));
      }
    }
  }
  walk(servicesRoot);
  return `V${maxVersion + 1}`;
}

const opts = parseArgs(process.argv.slice(2));
if (opts.help || !opts.object) {
  console.log(`用法：
  node scripts/scaffold-business-object.mjs \\
    --kind <MASTER_DATA|TRANSACTION> \\
    --service <相对 backend/services/ 的服务目录，如 master-data-service 或 supply-chain-service/agreement> \\
    --basePackage <Java 根包，如 com.appnexus.supplychain.agreement> \\
    --module <前端模块名，如 supply-chain 或 master-data> \\
    --feature <小写功能包段，如 requisition> \\
    --object <业务对象编码 UpperCamelCase，如 PurchaseRequisition> \\
    --table <物理表名 snake_case，如 pr_purchase_requisition> \\
    --nameZh <中文名称> \\
    --nameEn <英文名称> \\
    --route <HTTP 基路径，如 /api/supply-chain/purchase-requisitions> \\
    --pagePath <前端路由，如 /supply-chain/purchase-requisitions> \\
    [--migration V275] [--out <输出目录，默认仓库根目录>] [--dry-run] [--force]`);
  process.exit(opts.help ? 0 : 1);
}

const required = ["kind", "service", "basePackage", "module", "feature", "object", "table", "nameZh", "nameEn", "route", "pagePath"];
for (const key of required) {
  if (!opts[key]) {
    console.error(`缺少必填参数 --${key}`);
    process.exit(1);
  }
}

const kind = String(opts.kind).toUpperCase();
if (!["MASTER_DATA", "TRANSACTION"].includes(kind)) {
  console.error("--kind 仅允许 MASTER_DATA 或 TRANSACTION");
  process.exit(1);
}
if (!/^[A-Z][A-Za-z0-9]{1,63}$/.test(opts.object)) {
  console.error("--object 必须为 UpperCamelCase 英文标识");
  process.exit(1);
}
if (!/^[a-z][a-z0-9]{1,31}$/.test(opts.feature)) {
  console.error("--feature 必须为全小写英文包段");
  process.exit(1);
}
if (!/^[a-z][a-z0-9_]{2,63}$/.test(opts.table)) {
  console.error("--table 必须为小写下划线表名");
  process.exit(1);
}
if (!opts.route.startsWith("/api/")) {
  console.error("--route 必须以 /api/ 开头");
  process.exit(1);
}

const objectName = opts.object;
const camelName = toCamel(objectName);
const kebabName = toKebab(objectName);
const feature = opts.feature;
const moduleName = opts.module;
const basePackage = opts.basePackage;
const basePkgPath = basePackage.replace(/\./g, "/");
const serviceRoot = path.posix.join("backend/services", opts.service.replace(/\\/g, "/"));
const javaRoot = path.posix.join(serviceRoot, "src/main/java", basePkgPath);
const resRoot = path.posix.join(serviceRoot, "src/main/resources");
const migrationVersion = opts.migration || detectNextMigrationVersion();
const resourceKey = `${moduleName.replace(/-/g, "")}.${feature}`;
const tableName = opts.table;
const today = new Date().toISOString().slice(0, 10);
const outRoot = opts.out ? path.resolve(opts.out) : repoRoot;
const isTransaction = kind === "TRANSACTION";

const files = [];
const add = (relPath, content) => files.push({ relPath, content });

// 1. Flyway SQL（严格包含单列 id、tenant_id、四审计列中文注释及租户前缀索引）
add(
  path.posix.join(resRoot, `db/migration/${migrationVersion}__${tableName}.sql`),
  `-- ${opts.nameZh}（${objectName}）自有主表；遵循单列 id 主键、tenant_id 归属与全局四审计列规范。
CREATE TABLE ${tableName} (
    id BINARY(16) NOT NULL PRIMARY KEY COMMENT '${opts.nameZh}主键 UUID',
    tenant_id BINARY(16) NOT NULL COMMENT '归属租户 UUID',
    code VARCHAR(64) NOT NULL COMMENT '${opts.nameZh}编码，租户内唯一且创建后不可修改',
    name VARCHAR(200) NOT NULL COMMENT '${opts.nameZh}名称',
    ${isTransaction ? "status VARCHAR(32) NOT NULL DEFAULT 'DRAFT' COMMENT '单据状态（DRAFT/SUBMITTED/EFFECTIVE/CLOSED）'," : "enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '启停状态（TRUE 启用 / FALSE 停用）',"}
    remarks VARCHAR(500) NULL COMMENT '备注说明，最多 500 字符',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    created_by BINARY(16) NULL COMMENT '创建人账号 UUID，系统执行或历史未知允许为 NULL',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 创建时间',
    updated_by BINARY(16) NULL COMMENT '最后修改人账号 UUID，系统执行或历史未知允许为 NULL',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '数据库生成的 UTC 最后修改时间',
    UNIQUE KEY uk_${tableName}_tenant_code (tenant_id, code),
    KEY idx_${tableName}_tenant_updated (tenant_id, updated_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='${opts.nameZh}主表';
`
);

// 2. 六边形 6 个包 + 全套中文 package-info.java
const pkgInfos = [
  ["api", `${opts.nameZh}（${objectName}）公开用例接口与稳定契约包。仅依赖 JDK 与稳定公开契约，禁止依赖适配器或持久化实现。`],
  ["domain", `${opts.nameZh}（${objectName}）纯领域规则包。禁止依赖 Spring、MyBatis、Servlet 或其他技术框架。`],
  ["application", `${opts.nameZh}（${objectName}）应用用例与输出端口包。负责授权编排、业务校验与事务边界，禁止直接依赖 SQL 或 Mapper。`],
  ["adapter/integration", `${opts.nameZh}（${objectName}）唯一业务对象声明与字段路由适配包。实现 BusinessObjects.Provider 与 ObjectFieldRoutes.Provider。`],
  ["adapter/web", `${opts.nameZh}（${objectName}）HTTP 入站适配包。所有端点仅通过 @OperationBinding(reference=true) 引用操作，禁止注入 Mapper。`],
  ["adapter/persistence", `${opts.nameZh}（${objectName}）MyBatis 出站持久化适配包。所有 SQL 强制绑定租户与统一行范围谓词。`]
];
for (const [layer, desc] of pkgInfos) {
  const javaPkg = `${basePackage}.${layer.replace(/\//g, ".")}.${feature}`;
  add(
    path.posix.join(javaRoot, layer, feature, "package-info.java"),
    `/**\n * ${desc}\n * 迁移状态：新建标准六边形模块。\n */\npackage ${javaPkg};\n`
  );
}

// 2.1 api
add(
  path.posix.join(javaRoot, `api/${feature}/${objectName}Management.java`),
  `package ${basePackage}.api.${feature};

import java.util.List;
import java.util.UUID;

/**
 * ${opts.nameZh}（${objectName}）公开管理用例接口。
 * 调用方不传入租户或操作者身份，所有鉴权与租户上下文均在服务端从可信会话解析。
 */
public interface ${objectName}Management {
    /** 唯一业务对象编码。 */
    String OBJECT = "${objectName}";
    /** 统一权限与数据范围资源键。 */
    String RESOURCE = "${resourceKey}";

    /** 列表查询分页结果。 */
    record PageResult(List<Summary> rows, long total) {}

    /** 只读摘要投影。 */
    record Summary(
            UUID id,
            String code,
            String name,
            ${isTransaction ? "String status," : "boolean enabled,"}
            String remarks,
            long version) {}

    /** 新增输入契约。 */
    record CreateCommand(String code, String name, String remarks) {}

    /** 修改输入契约；须回传最近读取的乐观锁版本号。 */
    record UpdateCommand(String name, String remarks, long version) {}

    /** 按租户与授权行范围分页查询${opts.nameZh}。 */
    PageResult list(String keyword, int page, int pageSize);

    /** 新增${opts.nameZh}并返回服务端生成的记录 UUID。 */
    UUID create(CreateCommand command);

    /** 按乐观锁版本更新${opts.nameZh}。 */
    void update(UUID id, UpdateCommand command);
}
`
);

// 2.2 domain
add(
  path.posix.join(javaRoot, `domain/${feature}/${objectName}Rules.java`),
  `package ${basePackage}.domain.${feature};

/**
 * ${opts.nameZh}（${objectName}）纯领域校验规则，零框架依赖。
 */
public final class ${objectName}Rules {
    private static final int CODE_MAX_LENGTH = 64;
    private static final int NAME_MAX_LENGTH = 200;
    private static final int REMARKS_MAX_LENGTH = 500;

    private ${objectName}Rules() {}

    /** 规范化并校验编码（1..64 位非空字符串）。 */
    public static String requireCode(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().length() > CODE_MAX_LENGTH) {
            throw new IllegalArgumentException("${objectName} code is invalid");
        }
        return raw.trim();
    }

    /** 规范化并校验名称（1..200 位非空字符串）。 */
    public static String requireName(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("${objectName} name is invalid");
        }
        return raw.trim();
    }

    /** 规范化可选备注（最多 500 字符）。 */
    public static String optionalRemarks(String raw) {
        if (raw == null || raw.isBlank()) return null;
        var trimmed = raw.trim();
        if (trimmed.length() > REMARKS_MAX_LENGTH) {
            throw new IllegalArgumentException("${objectName} remarks too long");
        }
        return trimmed;
    }
}
`
);

// 2.3 application
add(
  path.posix.join(javaRoot, `application/${feature}/${objectName}Repository.java`),
  `package ${basePackage}.application.${feature};

import ${basePackage}.api.${feature}.${objectName}Management;
import java.util.UUID;

/**
 * ${opts.nameZh}（${objectName}）持久化输出端口，仅允许本模块 persistence 适配器实现。
 */
public interface ${objectName}Repository {
    /** 在调用方已验证权限与行范围前提下分页查询。 */
    ${objectName}Management.PageResult list(UUID tenantId, String keyword, int offset, int limit);

    /** 写入新记录并返回生成主键；调用前必须已完成授权与写许可签发。 */
    UUID insert(UUID tenantId, UUID actorId, String code, String name, String remarks);

    /** 按乐观锁版本更新记录，返回受影响行数（0 表示版本冲突或不可访问）。 */
    int update(UUID tenantId, UUID actorId, UUID id, long expectedVersion, String name, String remarks);
}
`
);

add(
  path.posix.join(javaRoot, `application/${feature}/${objectName}Service.java`),
  `package ${basePackage}.application.${feature};

import ${basePackage}.api.${feature}.${objectName}Management;
import ${basePackage}.domain.${feature}.${objectName}Rules;
import java.util.Objects;
import java.util.UUID;

/**
 * ${opts.nameZh}（${objectName}）应用用例实现骨架。
 * TODO: 注入平台可信租户上下文与 AccessPlanning/WriteGate，严格遵守「先 gate.authorize() -> 再锁行与校验版本 -> 再落库」顺序。
 */
public class ${objectName}Service implements ${objectName}Management {
    private final ${objectName}Repository repository;

    public ${objectName}Service(${objectName}Repository repository) {
        this.repository = Objects.requireNonNull(repository);
    }

    @Override
    public PageResult list(String keyword, int page, int pageSize) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        throw new UnsupportedOperationException("TODO: 接入可信租户上下文、AccessPlanning 行范围计划后调用 repository.list");
    }

    @Override
    public UUID create(CreateCommand command) {
        ${objectName}Rules.requireCode(command.code());
        ${objectName}Rules.requireName(command.name());
        ${objectName}Rules.optionalRemarks(command.remarks());
        throw new UnsupportedOperationException("TODO: 先通过 WriteGate 签发写许可，再调用 repository.insert");
    }

    @Override
    public void update(UUID id, UpdateCommand command) {
        Objects.requireNonNull(id);
        ${objectName}Rules.requireName(command.name());
        ${objectName}Rules.optionalRemarks(command.remarks());
        throw new UnsupportedOperationException("TODO: 先通过 WriteGate 校验行范围与写许可，再按乐观锁 version 调用 repository.update");
    }
}
`
);

// 2.4 adapter/integration: Declaration + *.fields.xml
add(
  path.posix.join(javaRoot, `adapter/integration/${feature}/${objectName}Declaration.java`),
  `package ${basePackage}.adapter.integration.${feature};

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.InteractionContract;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldRoutes;
import ${basePackage}.api.${feature}.${objectName}Management;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * ${opts.nameZh}（${objectName}）唯一业务对象声明与声明式字段路由提供方。
 * 关联字段模型资源：${objectName}.fields.xml。
 */
@Component
public final class ${objectName}Declaration implements Provider, ObjectFieldRoutes.Provider {
    private static final String PATH = "${opts.route}";
    private static final String RESOURCE = ${objectName}Management.RESOURCE;
    private static final ObjectFieldRoutes ROUTES =
            ObjectFieldRoutes.load(${objectName}Declaration.class, ${objectName}Management.OBJECT);

    @Override
    public Optional<ObjectFieldModel> fieldModel() {
        return Optional.of(ROUTES.model());
    }

    @Override
    public ObjectFieldRoutes fieldRoutes() {
        return ROUTES;
    }

    @Override
    public Descriptor descriptor() {
        var operations = List.of(
                operation("list", "查询${opts.nameZh}", "Read ${opts.nameEn}", "read", "GET", ""),
                operation("create", "新增${opts.nameZh}", "Create ${opts.nameEn}", "create", "POST", ""),
                operation("update", "修改${opts.nameZh}", "Update ${opts.nameEn}", "update", "PUT", "/{id}"));
        var opScopes = operations.stream()
                .collect(Collectors.toMap(Operation::operationCode, ignored -> Set.of("ALL", "RULES")));
        var resource = new DataResource(RESOURCE, "", "${opts.nameZh}", "${opts.nameEn}", List.of());
        var dataAccess = new DataAccess("TENANT", List.of(resource), opScopes, List.of(
                new DataDimension("code", "编码", "Code", "TEXT", Set.of("EQ", "IN"), "TEXT", "", Set.of("list")),
                new DataDimension("name", "名称", "Name", "TEXT", Set.of("EQ", "IN"), "TEXT", "", Set.of("list")),
                new DataDimension("createdBy", "创建人账号", "Created by", "UUID", Set.of("EQ"), "ACCOUNT", "",
                        Set.of("list"), Set.of("CURRENT_ACCOUNT"))));
        return new Descriptor(
                ${objectName}Management.OBJECT,
                "${opts.nameZh}",
                "${opts.nameEn}",
                "${moduleName}",
                1,
                Category.${kind},
                List.of(),
                operations,
                dataAccess,
                List.of(new CodingField("code", "create", 64)));
    }

    private static Operation operation(String code, String nameZh, String nameEn,
                                       String action, String method, String suffix) {
        String opId = ${objectName}Management.OBJECT + "." + code;
        return new Operation(
                code,
                nameZh,
                nameEn,
                RESOURCE + ":" + action,
                opId,
                new InteractionContract(
                        "${moduleName}.${feature}." + code,
                        1,
                        ${objectName}Management.OBJECT,
                        code,
                        InteractionContract.Trigger.USER_ACTION,
                        List.of()),
                new PageOperation("${opts.pagePath}", "${opts.pagePath}", nameZh, nameEn, method, PATH + suffix),
                List.of());
    }
}
`
);

add(
  path.posix.join(resRoot, `${basePkgPath}/adapter/integration/${feature}/${objectName}.fields.xml`),
  `<?xml version='1.0' encoding='utf-8'?>
<object type="${objectName}">
  <!-- 1. ${tableName} 全部自有物理列 -->
  <field key="id" type="UUID" source="${tableName}.id，服务端生成主键 UUID" />
  <field key="tenantId" type="UUID" source="${tableName}.tenant_id，归属租户 UUID" />
  <field key="code" type="TEXT" source="${tableName}.code，租户内唯一编码，创建后不可修改" />
  <field key="name" type="TEXT" source="${tableName}.name，名称" />
  ${isTransaction ? `<field key="status" type="TEXT" source="${tableName}.status，单据状态" />` : `<field key="enabled" type="BOOLEAN" source="${tableName}.enabled，启停状态" />`}
  <field key="remarks" type="TEXT" source="${tableName}.remarks，备注说明" />
  <field key="version" type="LONG" source="${tableName}.version，乐观锁版本号" />
  <field key="createdBy" type="UUID" source="${tableName}.created_by，创建人账号 UUID" />
  <field key="createdAt" type="TIMESTAMP" source="${tableName}.created_at，UTC 创建时间" />
  <field key="updatedBy" type="UUID" source="${tableName}.updated_by，最后修改人账号 UUID" />
  <field key="updatedAt" type="TIMESTAMP" source="${tableName}.updated_at，UTC 修改时间" />

  <!-- 2. 查询分页及衍生展示字段 -->
  <field key="derived.keyword" type="TEXT" source="列表查询关键词" />
  <field key="derived.page" type="INTEGER" source="分页页码（从 1 开始）" />
  <field key="derived.pageSize" type="INTEGER" source="分页每页条数" />
  <field key="derived.total" type="LONG" source="COUNT(*)，授权范围内总条数" />

  <!-- 3. 视图定义 -->
  <view name="inCreate">
    <bind path="code" field="code" />
    <bind path="name" field="name" />
    <bind path="remarks" field="remarks" />
  </view>
  <view name="inUpdate">
    <bind path="name" field="name" />
    <bind path="remarks" field="remarks" />
    <bind path="version" field="version" />
  </view>
  <view name="outSummary">
    <bind path="id" field="id" />
    <bind path="code" field="code" />
    <bind path="name" field="name" />
    ${isTransaction ? `<bind path="status" field="status" />` : `<bind path="enabled" field="enabled" />`}
    <bind path="remarks" field="remarks" />
    <bind path="version" field="version" />
  </view>

  <!-- 4. HTTP 路由入参拦截与响应投影绑定 -->
  <route operation="list" method="GET" path="${opts.route}">
    <query param="keyword" field="derived.keyword" />
    <query param="page" field="derived.page" />
    <query param="pageSize" field="derived.pageSize" />
    <response>
      <bind path="rows[]" view="outSummary" />
      <bind path="total" field="derived.total" />
    </response>
  </route>
  <route operation="create" method="POST" path="${opts.route}">
    <body view="inCreate" />
    <response>
      <bind path="id" field="id" />
    </response>
  </route>
  <route operation="update" method="PUT" path="${opts.route}/{id}">
    <pathVar name="id" field="id" />
    <body view="inUpdate" />
  </route>
</object>
`
);

// 2.5 adapter/web: Controller
add(
  path.posix.join(javaRoot, `adapter/web/${feature}/${objectName}Controller.java`),
  `package ${basePackage}.adapter.web.${feature};

import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.OperationBinding;
import ${basePackage}.api.${feature}.${objectName}Management;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * ${opts.nameZh}（${objectName}）HTTP 入口；仅引用唯一声明的操作编码，由统一拦截器与用例层执行鉴权。
 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS)
@RequestMapping("${opts.route}")
public class ${objectName}Controller {
    private final ${objectName}Management management;

    public ${objectName}Controller(${objectName}Management management) {
        this.management = management;
    }

    @OperationBinding(id = "${objectName}.list", reference = true, enforceDeclaredPermission = true)
    @GetMapping
    public ResponseEntity<${objectName}Management.PageResult> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(management.list(keyword, page, pageSize));
    }

    @OperationBinding(id = "${objectName}.create", reference = true, enforceDeclaredPermission = true)
    @PostMapping
    public ResponseEntity<Map<String, UUID>> create(@RequestBody ${objectName}Management.CreateCommand command) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(Map.of("id", management.create(command)));
    }

    @OperationBinding(id = "${objectName}.update", reference = true, enforceDeclaredPermission = true)
    @PutMapping("/{id}")
    public ResponseEntity<Void> update(@PathVariable UUID id,
                                       @RequestBody ${objectName}Management.UpdateCommand command) {
        management.update(id, command);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
`
);

// 2.6 adapter/persistence: Mapper
add(
  path.posix.join(javaRoot, `adapter/persistence/${feature}/${objectName}Mapper.java`),
  `package ${basePackage}.adapter.persistence.${feature};

import com.appnexus.mybatis.scope.TenantScoped;
import org.apache.ibatis.annotations.Mapper;

/**
 * ${opts.nameZh}（${objectName}）MyBatis SQL 映射接口；所有语句必须显式绑定租户与公共行范围谓词。
 */
@Mapper
@TenantScoped(tables = { "${tableName}" })
public interface ${objectName}Mapper {
    // TODO: 按 SupplyAgreement / AccountingGroup 样板补充带 #{tenant} 与行范围谓词的查询与写入语句。
}
`
);

// 3. 前端领域模块组件（零 @/ 导入，遵循 13.1.1 inheritAttrs: false + v-bind="$attrs"）
add(
  `frontend/modules/${moduleName}/src/${feature}/${objectName}Workspace.vue`,
  `<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import {
  AppPagination,
  BusinessWorkspace,
  FloatingError,
  ManagementTable,
  type ManagementColumn
} from "@appnexus/ui";

defineOptions({ inheritAttrs: false });

/** ${opts.nameZh}摘要行契约，字段可见性受服务端字段保护控制。 */
export interface ${objectName}Row {
  id: string;
  code: string;
  name: string;
  ${isTransaction ? "status: string;" : "enabled: boolean;"}
  remarks?: string;
  version: number;
}

/** 宿主注入的 ${opts.nameZh} API 契约；领域组件严禁直接导入 @/ 宿主路径。 */
export interface ${objectName}Api {
  list(params: { keyword?: string; page: number; pageSize: number }): Promise<{ rows: ${objectName}Row[]; total: number }>;
  create(input: { code: string; name: string; remarks?: string }): Promise<{ id: string }>;
  update(id: string, input: { name: string; remarks?: string; version: number }): Promise<void>;
}

const props = defineProps<{
  api: ${objectName}Api;
  errorText: (cause: unknown) => string;
}>();

const { t } = useI18n();
const keyword = ref("");
const page = ref(1);
const pageSize = ref(20);
const loading = ref(false);
const error = ref("");
const rows = ref<${objectName}Row[]>([]);
const total = ref(0);
let sequence = 0;

const columns = computed<ManagementColumn[]>(() => [
  { key: "code", prop: "code", label: t("${camelName}.fields.code"), minWidth: 160 },
  { key: "name", prop: "name", label: t("${camelName}.fields.name"), minWidth: 200 },
  { key: "remarks", prop: "remarks", label: t("${camelName}.fields.remarks"), minWidth: 220 }
]);

async function load(targetPage = page.value, targetSize = pageSize.value) {
  const token = ++sequence;
  loading.value = true;
  error.value = "";
  try {
    const result = await props.api.list({ keyword: keyword.value || undefined, page: targetPage, pageSize: targetSize });
    if (token !== sequence) return;
    rows.value = result.rows;
    total.value = result.total;
    page.value = targetPage;
    pageSize.value = targetSize;
  } catch (cause) {
    if (token === sequence) error.value = props.errorText(cause);
  } finally {
    if (token === sequence) loading.value = false;
  }
}

function reset() {
  keyword.value = "";
  void load(1);
}

onMounted(() => { void load(1); });
</script>

<template>
  <BusinessWorkspace v-bind="$attrs" :title="t('${camelName}.title')">
    <template #search>
      <el-form inline @submit.prevent="load(1)">
        <el-form-item :label="t('${camelName}.filters.keyword')">
          <el-input v-model.trim="keyword" maxlength="100" clearable />
        </el-form-item>
        <el-form-item class="management-filter-actions">
          <el-button v-operation="'${objectName}.list'" type="primary" native-type="submit" :loading="loading">
            {{ t("masterData.search") }}
          </el-button>
          <el-button v-operation="'${objectName}.list'" :disabled="loading" @click="reset">
            {{ t("masterData.reset") }}
          </el-button>
        </el-form-item>
      </el-form>
    </template>
    <template #data>
      <FloatingError :title="error" />
      <ManagementTable
        embedded
        heading-level="h2"
        :title="t('${camelName}.title')"
        :rows="rows"
        :total="total"
        :columns="columns"
        :loading="loading"
        :excel-export="false"
        :paginate-locally="false"
        row-key="id"
        @refresh="load()"
      >
        <template #pagination>
          <AppPagination
            :current-page="page"
            :page-size="pageSize"
            :total="total"
            :disabled="loading"
            layout="total, sizes, prev, pager, next, jumper"
            @update:current-page="value => load(value)"
            @update:page-size="size => load(1, size)"
          />
        </template>
      </ManagementTable>
    </template>
  </BusinessWorkspace>
</template>
`
);

// 4. 宿主 API 客户端（统一使用 http.mutate()，零手写 /bff/csrf）
add(
  `frontend/apps/admin/src/api/${camelName}.ts`,
  `import { http } from "@/utils/http";

const root = "${opts.route}";
const item = (id: string) => root + "/" + encodeURIComponent(id);

/** ${opts.nameZh}（${objectName}）HTTP 适配器；所有写操作统一经由 http.mutate 附带会话 CSRF。 */
export const ${camelName}Api = {
  list(params: { keyword?: string; page: number; pageSize: number }) {
    return http.request<{ rows: any[]; total: number }>("get", root, { params });
  },
  create(input: { code: string; name: string; remarks?: string }, requestId: string = crypto.randomUUID()) {
    return http.mutate<{ id: string }>("post", root, { data: input }, { idempotencyKey: requestId });
  },
  update(id: string, input: { name: string; remarks?: string; version: number }, requestId: string = crypto.randomUUID()) {
    return http.mutate<void>("put", item(id), { data: input }, { idempotencyKey: requestId });
  }
};
`
);

// 5. 宿主薄壳页面（透传 $attrs，承接 main-content）
add(
  `frontend/apps/admin/src/views/${moduleName}/${kebabName}.vue`,
  `<script setup lang="ts">
import ${objectName}Workspace from "@appnexus/${moduleName}/${kebabName}";
import { ${camelName}Api } from "@/api/${camelName}";
import { requestErrorMessage } from "@/utils/http";

defineOptions({ inheritAttrs: false });
</script>

<template>
  <${objectName}Workspace
    v-bind="$attrs"
    :api="${camelName}Api"
    :error-text="requestErrorMessage"
  />
</template>
`
);

// 6. 双语词条待粘贴片段（防止手动遗漏对称键）
add(
  `frontend/modules/${moduleName}/src/${feature}/locales-snippet.zh-CN.yaml`,
  `# 合并至 frontend/apps/admin/locales/zh-CN.yaml 顶层（合并后删除本片段文件，并运行 node frontend/scripts/check-locales.mjs）
${camelName}:
  title: "${opts.nameZh}"
  filters:
    keyword: "编码或名称"
  fields:
    code: "编码"
    name: "名称"
    remarks: "备注"
`
);

add(
  `frontend/modules/${moduleName}/src/${feature}/locales-snippet.en.yaml`,
  `# Merge into top-level frontend/apps/admin/locales/en.yaml (delete snippet after merging, then run node frontend/scripts/check-locales.mjs)
${camelName}:
  title: "${opts.nameEn}"
  filters:
    keyword: "Code or name"
  fields:
    code: "Code"
    name: "Name"
    remarks: "Remarks"
`
);

// 7. 交付门禁检查记录初始模板
add(
  `docs/validation/${today}-${objectName}-交付检查.md`,
  `# 功能交付门禁检查：${opts.nameZh}（${objectName}）

日期：${today}  
版本依据：待填写  
需求及验收目标：待填写  
对象/操作、管理域及影响模块：\`${objectName}\`（${kind} / 租户业务域 / \`${opts.service}\` + \`@appnexus/${moduleName}\`）  
实际交付范围与明确排除项：待填写  
环境及数据规模：待填写  

| 编号 | 适用性及理由 | 状态 | 实际检查/命令 | 结果与证据位置 | 未完成项及影响 |
|---|---|---|---|---|---|
| G01 | 必审 | 待填写 | | | |
| G02 | 必审 | 待填写 | | | |
| G03 | 必审 | 待填写 | | | |
| G04 | 必审 | 待填写 | | | |
| G05 | 必审 | 待填写 | | | |
| G06 | 必审 | 待填写 | | | |
| G07 | 必审 | 待填写 | | | |
| G08 | 必审 | 待填写 | | | |
| G09 | 必审 | 待填写 | | | |
| C01 | 适用 | 待填写 | | | |
| C02 | 适用 | 待填写 | | | |
| C03 | 适用 | 待填写 | | | |
| C04 | 适用 | 待填写 | | | |
| C05 | 适用 | 待填写 | | | |
| C06 | 适用 | 待填写 | | | |
| C07 | 适用 | 待填写 | | | |
| C08 | 适用 | 待填写 | | | |
| C09 | 适用 | 待填写 | | | |
| C10 | 待判定 | 待填写 | | | |

结论：未满足交付门禁  
阻断项及后续处理：待实现与验证  
`
);

if (opts["dry-run"]) {
  console.log(`[dry-run] 将生成 ${files.length} 个文件（目标根目录：${outRoot}，迁移版本：${migrationVersion}）：`);
  for (const f of files) console.log("  - " + f.relPath);
  process.exit(0);
}

const existing = files.filter(f => fs.existsSync(path.join(outRoot, f.relPath)));
if (existing.length && !opts.force) {
  console.error("以下目标文件已存在，为防误覆盖已中止（如确认覆盖请传入 --force）：");
  for (const f of existing) console.error("  - " + f.relPath);
  process.exit(1);
}

for (const f of files) {
  const full = path.join(outRoot, f.relPath);
  fs.mkdirSync(path.dirname(full), { recursive: true });
  fs.writeFileSync(full, f.content, "utf8");
}

console.log(`脚手架生成完成：共写入 ${files.length} 个合规骨架文件（迁移版本 ${migrationVersion}，根目录 ${outRoot}）。`);
console.log("下一步清单：");
console.log(`  1. 在 frontend/modules/${moduleName}/package.json 的 exports 注册 "./${kebabName}": "./src/${feature}/${objectName}Workspace.vue"`);
console.log(`  2. 将 locales-snippet.*.yaml 合并入 zh-CN.yaml / en.yaml 后删除片段文件`);
console.log(`  3. 在后端 bootstrap 装配与前端 navigation.ts 注册路由 "${opts.pagePath}"`);
console.log(`  4. 运行 powershell -ExecutionPolicy Bypass -File scripts/verify-local.ps1 -Mode Full`);
