package com.appnexus.platform.managementapi.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Access;
import com.appnexus.contracts.businessobject.ObjectFieldModel.Field;
import java.util.*;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 业务对象配置（BusinessObject）自有 15 张持久化表及 31 个操作的完整字段模型与入参上限校验器。
 * <p>仅登记元数据与操作读写边界，不包含实例数据；写入入口先按操作上限拦截越界键，再交由原用例执行授权与事务。
 */
final class BusinessObjectFieldModel {
    static final ObjectFieldModel MODEL = build();

    private BusinessObjectFieldModel() {}

    /**
     * 先按目标操作的写入字段上限核对原始请求 JSON，拒绝未声明键后再绑定既有用例 DTO。
     * @param operation BusinessObject 操作编码，须已在唯一字段模型登记
     * @param raw 反序列化后的原始 JSON 键值映射，不允许为空
     * @param target 目标 DTO 类型
     * @param json JSON 映射器
     * @param <T> DTO 类型参数
     * @return 通过字段白名单校验并成功绑定的 DTO 实例
     * @throws Rejection 当入参为空、含未声明字段或类型不合法时抛出 400 BUSINESS_OBJECT_INPUT_INVALID
     */
    static <T> T bind(String operation, Map<String, Object> raw, Class<T> target, JsonMapper json) {
        var access = MODEL.operations().get(operation);
        if (access == null || raw == null || !access.accepts(raw, "")) {
            throw new Rejection(400, "BUSINESS_OBJECT_INPUT_INVALID");
        }
        try {
            return json.convertValue(raw, target);
        } catch (IllegalArgumentException | JacksonException invalid) {
            throw new Rejection(400, "BUSINESS_OBJECT_INPUT_INVALID");
        }
    }

    private static ObjectFieldModel build() {
        var f = new LinkedHashMap<String, Field>();

        // 1. business_object_type（平台目录启停状态）
        put(f, "type.id", "LONG", "business_object_type.id，数据库生成记录主键");
        put(f, "type.objectType", "TEXT", "business_object_type.object_type，业务对象唯一编码");
        put(f, "type.enabled", "BOOLEAN", "business_object_type.enabled，平台目录启用状态");
        put(f, "type.revision", "LONG", "business_object_type.revision，平台启停乐观锁版本");
        put(f, "type.createdByName", "TEXT", "统一记录审计按授权解析创建账号名称");
        put(f, "type.updatedByName", "TEXT", "统一记录审计按授权解析修改账号名称");
        audit(f, "type", "business_object_type");

        // 2. business_object_tenant_grant（租户对象开放授权）
        put(f, "grant.id", "LONG", "business_object_tenant_grant.id，数据库生成记录主键");
        put(f, "grant.tenantId", "UUID", "business_object_tenant_grant.tenant_id，获授租户 UUID");
        put(f, "grant.objectType", "TEXT", "business_object_tenant_grant.object_type，可配置业务对象编码");
        put(f, "grant.enabled", "BOOLEAN", "business_object_tenant_grant.enabled，租户开放状态");
        put(f, "grant.createdByName", "TEXT", "统一记录审计按授权解析创建账号名称");
        put(f, "grant.updatedByName", "TEXT", "统一记录审计按授权解析修改账号名称");
        audit(f, "grant", "business_object_tenant_grant");

        // 3. business_object_configuration（租户草稿与生效绑定）
        put(f, "config.id", "LONG", "business_object_configuration.id，数据库生成记录主键");
        put(f, "config.tenantId", "UUID", "business_object_configuration.tenant_id，可信租户上下文");
        put(f, "config.objectType", "TEXT", "business_object_configuration.object_type，业务对象编码");
        put(f, "config.revision", "LONG", "business_object_configuration.revision，草稿与发布乐观锁版本");
        put(f, "config.publishedVersion", "INTEGER", "business_object_configuration.published_version，当前生效版本号");
        put(f, "config.draft", "JSON", "business_object_configuration.draft，当前租户草稿绑定 JSON");
        put(f, "config.published", "JSON", "business_object_configuration.published，当前租户生效绑定 JSON");
        put(f, "config.createdByName", "TEXT", "统一记录审计按授权解析创建账号名称");
        put(f, "config.updatedByName", "TEXT", "统一记录审计按授权解析修改账号名称");
        audit(f, "config", "business_object_configuration");

        // 4. business_object_configuration_version（不可变历史发布快照）
        put(f, "history.id", "LONG", "business_object_configuration_version.id，数据库生成记录主键");
        put(f, "history.tenantId", "UUID", "business_object_configuration_version.tenant_id，可信租户上下文");
        put(f, "history.objectType", "TEXT", "business_object_configuration_version.object_type，业务对象编码");
        put(f, "history.version", "INTEGER", "business_object_configuration_version.version，不可变发布版本号");
        put(f, "history.descriptorVersion", "INTEGER", "business_object_configuration_version.descriptor_version，发布时契约版本");
        put(f, "history.bindings", "JSON", "business_object_configuration_version.bindings，不可变绑定快照 JSON");
        put(f, "history.actor", "UUID", "business_object_configuration_version.actor，发布操作账号 UUID");
        put(f, "history.createdByName", "TEXT", "统一记录审计按授权解析创建账号名称");
        put(f, "history.updatedByName", "TEXT", "统一记录审计按授权解析修改账号名称");
        audit(f, "history", "business_object_configuration_version");

        // 5. business_object_resolution（幂等运行解析回执）
        put(f, "resolution.id", "UUID", "business_object_resolution.id，服务端生成解析回执 UUID");
        put(f, "resolution.tenantId", "UUID", "business_object_resolution.tenant_id，可信租户上下文");
        put(f, "resolution.actor", "UUID", "business_object_resolution.actor，触发账号 UUID");
        put(f, "resolution.requestKey", "UUID", "business_object_resolution.request_key，幂等请求键 UUID");
        put(f, "resolution.objectType", "TEXT", "business_object_resolution.object_type，目标业务对象编码");
        put(f, "resolution.objectId", "TEXT", "business_object_resolution.object_id，已授权业务记录标识");
        put(f, "resolution.basisVersion", "LONG", "business_object_resolution.basis_version，业务记录并发版本依据");
        put(f, "resolution.configurationVersion", "INTEGER", "business_object_resolution.configuration_version，命中发布配置版本");
        put(f, "resolution.definitionId", "TEXT", "business_object_resolution.definition_id，命中工作流定义标识");
        put(f, "resolution.definitionVersion", "INTEGER", "business_object_resolution.definition_version，命中工作流定义版本");
        put(f, "resolution.facts", "JSON", "business_object_resolution.facts，受控非敏感决策事实 JSON");
        put(f, "resolution.operationCode", "TEXT", "business_object_resolution.operation_code，目标操作编码");
        put(f, "resolution.service", "ENUM", "business_object_resolution.service，命中能力服务类型");
        put(f, "resolution.sceneCode", "TEXT", "business_object_resolution.scene_code，命中打印场景编码");
        put(f, "resolution.dataContract", "TEXT", "business_object_resolution.data_contract，命中能力数据契约编码");
        audit(f, "resolution", "business_object_resolution");

        // 6. business_object_audit（对象治理变更审计）
        put(f, "objectAudit.id", "LONG", "business_object_audit.id，数据库生成记录主键");
        put(f, "objectAudit.tenantId", "UUID", "business_object_audit.tenant_id，租户 UUID（平台操作为空）");
        put(f, "objectAudit.actor", "UUID", "business_object_audit.actor，操作账号 UUID");
        put(f, "objectAudit.objectType", "TEXT", "business_object_audit.object_type，受影响业务对象编码");
        put(f, "objectAudit.action", "TEXT", "business_object_audit.action，治理动作编码");
        audit(f, "objectAudit", "business_object_audit");

        // 7. business_object_entry_control_audit（入口管控变更日志）
        put(f, "entryControl.id", "LONG", "business_object_entry_control_audit.id，数据库生成记录主键");
        put(f, "entryControl.objectType", "TEXT", "business_object_entry_control_audit.object_type，业务对象编码");
        put(f, "entryControl.operationId", "TEXT", "business_object_entry_control_audit.operation_id，被管控页面操作标识");
        put(f, "entryControl.enabled", "BOOLEAN", "business_object_entry_control_audit.enabled，目标启停状态");
        put(f, "entryControl.reason", "TEXT", "business_object_entry_control_audit.reason，管控原因说明");
        put(f, "entryControl.actor", "UUID", "business_object_entry_control_audit.actor，平台管理员账号 UUID");
        audit(f, "entryControl", "business_object_entry_control_audit");

        // 8. business_object_page_relationships（入口关联快照）
        put(f, "pageRel.id", "LONG", "business_object_page_relationships.id，数据库生成记录主键");
        put(f, "pageRel.objectType", "TEXT", "business_object_page_relationships.object_type，业务对象编码");
        put(f, "pageRel.revision", "LONG", "business_object_page_relationships.revision，入口管控乐观锁版本");
        put(f, "pageRel.relationships", "JSON", "business_object_page_relationships.relationships，当前启用入口关联 JSON");
        put(f, "pageRel.disabledOperations", "JSON", "business_object_page_relationships.disabled_operations，已禁用入口标识列表 JSON");
        audit(f, "pageRel", "business_object_page_relationships");

        // 9. business_object_extension（补充字段定义与协作开关）
        put(f, "ext.id", "UUID", "business_object_extension.id，补充字段定义 UUID");
        put(f, "ext.tenantId", "UUID", "business_object_extension.tenant_id，可信租户上下文");
        put(f, "ext.objectType", "TEXT", "business_object_extension.object_type，所属业务对象编码");
        put(f, "ext.fieldKey", "TEXT", "business_object_extension.field_key，补充字段键（ext_* 或 _link）");
        put(f, "ext.fieldType", "ENUM", "business_object_extension.field_type，补充字段类型");
        put(f, "ext.label", "TEXT", "business_object_extension.label，补充字段展示名称或协作绑定摘要");
        put(f, "ext.revision", "LONG", "business_object_extension.revision，定义乐观锁版本");
        audit(f, "ext", "business_object_extension");

        // 10. business_object_extension_value（单据补充属性值）
        put(f, "extValue.id", "UUID", "business_object_extension_value.id，补充属性值 UUID");
        put(f, "extValue.tenantId", "UUID", "business_object_extension_value.tenant_id，可信租户上下文");
        put(f, "extValue.objectType", "TEXT", "business_object_extension_value.object_type，所属业务对象编码");
        put(f, "extValue.recordId", "UUID", "business_object_extension_value.record_id，所属业务记录 UUID");
        put(f, "extValue.fieldKey", "TEXT", "business_object_extension_value.field_key，补充字段键");
        put(f, "extValue.fieldValue", "TEXT", "business_object_extension_value.field_value，补充属性值文本");
        put(f, "extValue.revision", "LONG", "business_object_extension_value.revision，属性值乐观锁版本");
        audit(f, "extValue", "business_object_extension_value");

        // 11. business_object_link_run（跨对象协作执行记录）
        put(f, "linkRun.id", "UUID", "business_object_link_run.id，协作执行记录 UUID");
        put(f, "linkRun.tenantId", "UUID", "business_object_link_run.tenant_id，可信租户上下文");
        put(f, "linkRun.objectType", "TEXT", "business_object_link_run.object_type，来源对象编码");
        put(f, "linkRun.requestId", "UUID", "business_object_link_run.request_id，幂等请求键 UUID");
        put(f, "linkRun.targetOperation", "TEXT", "business_object_link_run.target_operation，目标业务操作标识");
        put(f, "linkRun.linkRevision", "LONG", "business_object_link_run.link_revision，执行时协作开关版本");
        put(f, "linkRun.resultCode", "TEXT", "business_object_link_run.result_code，执行结果编码");
        audit(f, "linkRun", "business_object_link_run");

        // 12. business_object_creation_plan（同步创建编排版本）
        put(f, "creation.id", "UUID", "business_object_creation_plan.id，创建编排版本 UUID");
        put(f, "creation.tenantId", "UUID", "business_object_creation_plan.tenant_id，可信租户上下文");
        put(f, "creation.objectType", "TEXT", "business_object_creation_plan.object_type，来源对象编码");
        put(f, "creation.revision", "LONG", "business_object_creation_plan.revision，创建编排修订号");
        put(f, "creation.enabled", "BOOLEAN", "business_object_creation_plan.enabled，启用状态");
        put(f, "creation.targetType", "TEXT", "business_object_creation_plan.target_type，目标业务对象编码");
        put(f, "creation.sourceVersion", "INTEGER", "business_object_creation_plan.source_version，来源契约版本");
        put(f, "creation.targetVersion", "INTEGER", "business_object_creation_plan.target_version，目标契约版本");
        put(f, "creation.mappingJson", "JSON", "business_object_creation_plan.mapping_json，受控字段映射 JSON");
        put(f, "creation.codeSuffix", "TEXT", "business_object_creation_plan.code_suffix，生成编码后缀");
        put(f, "creation.nameSuffix", "TEXT", "business_object_creation_plan.name_suffix，生成名称后缀");
        audit(f, "creation", "business_object_creation_plan");

        // 13. business_object_operation_plan（并行与条件编排版本）
        put(f, "opPlan.id", "UUID", "business_object_operation_plan.id，并行编排版本 UUID");
        put(f, "opPlan.tenantId", "UUID", "business_object_operation_plan.tenant_id，可信租户上下文");
        put(f, "opPlan.sourceType", "TEXT", "business_object_operation_plan.source_type，来源对象编码");
        put(f, "opPlan.sourceOp", "TEXT", "business_object_operation_plan.source_op，来源触发操作编码");
        put(f, "opPlan.revision", "LONG", "business_object_operation_plan.revision，编排修订号");
        put(f, "opPlan.planJson", "JSON", "business_object_operation_plan.plan_json，分支与阶段定义 JSON");
        audit(f, "opPlan", "business_object_operation_plan");

        // 14. business_object_action_job（编排分支投递作业）
        put(f, "job.id", "UUID", "business_object_action_job.id，分支作业 UUID");
        put(f, "job.tenantId", "UUID", "business_object_action_job.tenant_id，可信租户上下文");
        put(f, "job.eventId", "UUID", "business_object_action_job.event_id，关联可靠事件 UUID");
        put(f, "job.actorId", "UUID", "business_object_action_job.actor_id，发起账号 UUID");
        put(f, "job.memberId", "UUID", "business_object_action_job.member_id，租户成员 UUID");
        put(f, "job.sourceType", "TEXT", "business_object_action_job.source_type，来源对象编码");
        put(f, "job.sourceOp", "TEXT", "business_object_action_job.source_op，来源操作编码");
        put(f, "job.sourceId", "UUID", "business_object_action_job.source_id，来源记录 UUID");
        put(f, "job.sourceVersion", "LONG", "business_object_action_job.source_version，来源记录版本");
        put(f, "job.revision", "LONG", "business_object_action_job.revision，命中编排版本");
        put(f, "job.branchKey", "TEXT", "business_object_action_job.branch_key，命中分支槽位标识");
        put(f, "job.targetType", "TEXT", "business_object_action_job.target_type，目标对象编码");
        put(f, "job.targetOp", "TEXT", "business_object_action_job.target_op，目标操作编码");
        put(f, "job.targetId", "UUID", "business_object_action_job.target_id，目标记录 UUID");
        put(f, "job.targetVersion", "LONG", "business_object_action_job.target_version，目标记录版本");
        put(f, "job.resultCode", "TEXT", "business_object_action_job.result_code，执行结果编码");
        put(f, "job.traceId", "UUID", "business_object_action_job.trace_id，整链追踪 UUID");
        put(f, "job.batchId", "UUID", "business_object_action_job.batch_id，同阶段批次 UUID");
        put(f, "job.parentEventId", "UUID", "business_object_action_job.parent_event_id，上游事件 UUID");
        put(f, "job.stageNo", "INTEGER", "business_object_action_job.stage_no，阶段序号");
        put(f, "job.undoEnabled", "BOOLEAN", "business_object_action_job.undo_enabled，是否启用失败补偿");
        audit(f, "job", "business_object_action_job");

        // 15. business_object_action_batch（阶段汇聚批次）
        put(f, "batch.id", "UUID", "business_object_action_batch.id，阶段批次 UUID");
        put(f, "batch.tenantId", "UUID", "business_object_action_batch.tenant_id，可信租户上下文");
        put(f, "batch.traceId", "UUID", "business_object_action_batch.trace_id，整链追踪 UUID");
        put(f, "batch.stageNo", "INTEGER", "business_object_action_batch.stage_no，阶段序号");
        put(f, "batch.remaining", "INTEGER", "business_object_action_batch.remaining，剩余未完成作业数");
        put(f, "batch.failed", "INTEGER", "business_object_action_batch.failed，失败作业数");
        put(f, "batch.state", "ENUM", "business_object_action_batch.state，批次汇聚状态");
        audit(f, "batch", "business_object_action_batch");

        // 16. HTTP 写入 DTO 精确路径（与 BusinessObjectController 固定记录一一对应）
        put(f, "revision", "LONG", "请求契约乐观锁版本号，防并发覆盖");
        put(f, "enabled", "BOOLEAN", "请求契约启停开关或开放授权状态");
        put(f, "operationId", "TEXT", "PageControl.operationId，被管控操作标识");
        put(f, "reason", "TEXT", "PageControl.reason，管控原因，最多200字");

        // Draft / Release bindings[*]
        putBindingFields(f, "bindings.");

        // Release nested creation（复用 business_object_creation_plan 已声明的 revision/enabled/sourceVersion/targetVersion/codeSuffix/nameSuffix）
        put(f, "creation.target", "TEXT", "Release.creation.target，目标业务对象编码");
        put(f, "creation.mapping.*", "TEXT", "Release.creation.mapping，目标字段到来源字段的受控映射");

        put(f, "operations.trigger", "TEXT", "Release.operations.trigger，来源触发操作编码");
        put(f, "operations.revision", "LONG", "Release.operations.revision，并行编排修订号");
        put(f, "operations.enabled", "BOOLEAN", "Release.operations.enabled，并行编排启停状态");
        put(f, "operations.sourceVersion", "INTEGER", "Release.operations.sourceVersion，来源契约版本");
        putBranchFields(f, "operations.branches.");

        put(f, "link.fieldKey", "TEXT", "Release.link.fieldKey，协作字段键");
        put(f, "link.fieldType", "ENUM", "Release.link.fieldType，协作字段类型");
        put(f, "link.label", "TEXT", "Release.link.label，协作标签");
        put(f, "link.revision", "LONG", "Release.link.revision，协作修订号");
        put(f, "link.mapping.*", "TEXT", "Release.link.mapping，协作前置字段映射");

        // PublishCreation top-level fields
        put(f, "target", "TEXT", "CreationRequest.target，目标业务对象编码");
        put(f, "sourceVersion", "INTEGER", "CreationRequest/OperationPlan.sourceVersion，来源契约版本");
        put(f, "targetVersion", "INTEGER", "CreationRequest.targetVersion，目标契约版本");
        put(f, "mapping.*", "TEXT", "CreationRequest/Extension.mapping，受控字段映射键值");
        put(f, "codeSuffix", "TEXT", "CreationRequest.codeSuffix，编码后缀");
        put(f, "nameSuffix", "TEXT", "CreationRequest.nameSuffix，名称后缀");

        // PublishOperations top-level fields
        put(f, "trigger", "TEXT", "OperationPlan.trigger，来源触发操作编码");
        putBranchFields(f, "branches.");

        // ConfigureStudio / SaveAttribute / RunLink top-level fields
        put(f, "fieldKey", "TEXT", "Extension/Attribute.fieldKey，补充字段键");
        put(f, "fieldType", "ENUM", "Extension.fieldType，补充字段类型");
        put(f, "label", "TEXT", "Extension.label，补充字段展示名称");
        put(f, "value", "TEXT", "Attribute.value，补充属性值文本");
        put(f, "linkRevision", "LONG", "Attribute.linkRevision，自动协作开关修订号");
        putLinkInputFields(f, "arrival.");
        putLinkInputFields(f, "command.");

        // ResolveIntegration & ExecutePlatformCommand top-level fields
        put(f, "objectType", "TEXT", "ResolveInput/Request.objectType，目标业务对象编码");
        put(f, "operationCode", "TEXT", "ResolveInput/Request.operationCode，目标操作编码");
        put(f, "objectId", "TEXT", "ResolveInput/Request.objectId，目标业务记录标识");
        put(f, "basisVersion", "LONG", "ResolveInput/Request.basisVersion，业务记录版本依据");
        put(f, "facts.*", "TEXT", "ResolveInput.facts，受控非敏感决策事实键值");
        put(f, "command.*", "JSON", "BusinessObjectExecution.Request.command，交由目标对象字段模型复核的命令参数");

        // 17. 查询与回执派生展示字段
        put(f, "view.descriptor", "JSON", "CatalogGovernanceService 投影的唯一业务对象 Descriptor 契约");
        put(f, "view.relations", "JSON", "CatalogGovernanceService 投影的正反向对象关系清单");
        put(f, "view.governanceTier", "ENUM", "ObjectGovernanceRules 推导的三层对象治理分级");
        put(f, "view.tenantConfigurable", "BOOLEAN", "是否允许平台开放至租户业务配置工作台");
        put(f, "view.capabilities", "JSON", "ObjectGovernanceRules 推导的可装配业务能力编码列表");
        put(f, "view.governanceSummary", "JSON", "仅平台目录返回的租户开放数与页面入口管控摘要，不含租户配置正文");
        put(f, "view.configurationSummary", "JSON", "仅租户目录返回的当前可信租户绑定、草稿、编码器与编排生效摘要");
        put(f, "view.fieldModel", "JSON", "仅平台目录返回的业务对象字段模型与操作读写上限");
        put(f, "view.candidates", "JSON", "平台入口管控的已登记页面候选操作清单");
        put(f, "view.capabilityEntry", "JSON", "CapabilityRegistry 返回的受信平台能力装配与引用条目");
        put(f, "view.readinessCheck", "JSON", "ReadinessDiagnosticsService 生成的静态/瞬时配置就绪检查项");
        put(f, "view.publishedHistory", "JSON", "TenantBindingService 返回的最近 20 条不可变历史快照及兼容标识");
        put(f, "view.studioSummary", "JSON", "OrchestrationPlanService 返回的扩展定义、协作日志与前置状态摘要");
        put(f, "view.recordOptions", "JSON", "OrchestrationPlanService 按字段保护与目标权限返回的原单补充属性与候选");
        put(f, "view.taskId", "UUID", "saveAttribute/runLink 触发协作后生成的目标记录或任务 UUID");
        put(f, "view.creationCatalog", "JSON", "OrchestrationPlanService 返回的同步创建候选与历史版本");
        put(f, "view.operationCatalog", "JSON", "OrchestrationPlanService 返回的并行/准备编排候选、方案与执行摘要");
        put(f, "view.traceEntry", "JSON", "OrchestrationPlanService 返回的编排链路作业、投递重试历史与回执摘要");
        put(f, "view.diagnosticsCheck", "JSON", "ObjectDiagnosticsController 返回的分层操作诊断项");
        put(f, "view.interactionContract", "JSON", "BusinessObjectController.contracts 返回的交互与能力契约清单");
        put(f, "view.printScene", "JSON", "BusinessObjectController.scenes 返回的同租户兼容打印场景");
        put(f, "view.workflowOption", "JSON", "BusinessObjectController.options 返回的同租户兼容已发布流程");
        put(f, "view.executionResult", "JSON", "PlatformObjectCommandController 返回的目标命令执行结果（受目标字段模型约束）");

        var bindingWritable = Set.of(
                "bindings.id", "bindings.name", "bindings.definitionId", "bindings.definitionVersion",
                "bindings.conditions.field", "bindings.conditions.operator", "bindings.conditions.value",
                "bindings.operationCode", "bindings.service", "bindings.operationId", "bindings.sceneCode");
        var releaseWritable = new LinkedHashSet<String>();
        releaseWritable.add("revision");
        releaseWritable.addAll(bindingWritable);
        releaseWritable.addAll(Set.of(
                "creation.revision", "creation.enabled", "creation.target", "creation.sourceVersion",
                "creation.targetVersion", "creation.mapping.*", "creation.codeSuffix", "creation.nameSuffix",
                "operations.trigger", "operations.revision", "operations.enabled", "operations.sourceVersion",
                "operations.branches.slot", "operations.branches.field", "operations.branches.operator",
                "operations.branches.expected", "operations.branches.target", "operations.branches.action",
                "operations.branches.targetVersion", "operations.branches.mapping.*", "operations.branches.codeSuffix",
                "operations.branches.nameSuffix", "operations.branches.stage", "operations.branches.compensate",
                "link.fieldKey", "link.fieldType", "link.label", "link.revision", "link.mapping.*"));

        var saveWritable = new LinkedHashSet<String>();
        saveWritable.add("revision");
        saveWritable.addAll(bindingWritable);

        var ops = new LinkedHashMap<String, Access>();
        ops.put("dispatchOperation", new Access(Set.of(), Set.of()));
        ops.put("release", new Access(Set.of(), releaseWritable));
        ops.put("traceOperations", new Access(Set.of("view.traceEntry", "job.traceId", "job.batchId", "job.eventId",
                "job.parentEventId", "job.stageNo", "job.sourceType", "job.sourceOp", "job.targetType", "job.targetOp",
                "job.branchKey", "job.revision", "job.resultCode", "batch.state", "batch.remaining", "batch.failed"), Set.of()));
        ops.put("operationPlans", new Access(Set.of("view.operationCatalog", "opPlan.revision", "opPlan.planJson"), Set.of()));
        ops.put("publishOperations", new Access(Set.of(), Set.of(
                "trigger", "revision", "enabled", "sourceVersion",
                "branches.slot", "branches.field", "branches.operator", "branches.expected",
                "branches.target", "branches.action", "branches.targetVersion", "branches.mapping.*",
                "branches.codeSuffix", "branches.nameSuffix", "branches.stage", "branches.compensate")));
        ops.put("creationPlan", new Access(Set.of("view.creationCatalog", "creation.revision", "creation.enabled",
                "creation.targetType", "creation.sourceVersion", "creation.targetVersion", "creation.mappingJson",
                "creation.codeSuffix", "creation.nameSuffix"), Set.of()));
        ops.put("publishCreation", new Access(Set.of(), Set.of(
                "revision", "enabled", "target", "sourceVersion", "targetVersion",
                "mapping.*", "codeSuffix", "nameSuffix")));
        ops.put("studio", new Access(Set.of("view.studioSummary", "ext.fieldKey", "ext.fieldType", "ext.label",
                "ext.revision", "linkRun.requestId", "linkRun.targetOperation", "linkRun.resultCode",
                "linkRun.linkRevision"), Set.of()));
        ops.put("configureStudio", new Access(Set.of(), Set.of(
                "fieldKey", "fieldType", "label", "revision", "mapping.*")));
        ops.put("recordOptions", new Access(Set.of("view.recordOptions", "ext.fieldKey", "ext.fieldType", "ext.label",
                "ext.revision", "extValue.fieldKey", "extValue.fieldValue", "extValue.revision"), Set.of()));
        ops.put("saveAttribute", new Access(Set.of("view.taskId"), Set.of(
                "fieldKey", "value", "revision", "linkRevision",
                "arrival.requestId", "arrival.templateId", "arrival.identity", "arrival.identifier")));
        ops.put("runLink", new Access(Set.of("view.taskId"), Set.of(
                "revision", "command.requestId", "command.templateId", "command.identity", "command.identifier")));
        ops.put("relationships", new Access(Set.of("pageRel.revision", "pageRel.relationships", "view.candidates"), Set.of()));
        ops.put("control", new Access(Set.of("pageRel.revision", "pageRel.relationships", "view.candidates"), Set.of(
                "revision", "operationId", "enabled", "reason")));
        ops.put("capabilities", new Access(Set.of("view.capabilityEntry"), Set.of()));
        ops.put("tenantCapabilities", new Access(Set.of("view.capabilityEntry"), Set.of()));
        ops.put("catalog", new Access(Set.of("view.descriptor", "view.relations", "type.enabled", "type.revision",
                "view.governanceTier", "view.tenantConfigurable", "view.capabilities", "view.governanceSummary", "view.fieldModel",
                "type.createdByName", "type.updatedByName",
                "type.createdBy", "type.createdAt", "type.updatedBy", "type.updatedAt"), Set.of()));
        ops.put("state", new Access(Set.of(), Set.of("revision", "enabled")));
        ops.put("grants", new Access(Set.of("grant.tenantId", "grant.enabled",
                "grant.createdBy", "grant.createdAt", "grant.updatedBy", "grant.updatedAt", "grant.createdByName", "grant.updatedByName"), Set.of()));
        ops.put("grant", new Access(Set.of(), Set.of("revision", "enabled")));
        ops.put("tenantCatalog", new Access(Set.of("view.descriptor", "view.relations", "type.enabled", "type.revision",
                "view.governanceTier", "view.tenantConfigurable", "view.capabilities", "view.configurationSummary",
                "type.createdByName", "type.updatedByName",
                "type.createdBy", "type.createdAt", "type.updatedBy", "type.updatedAt"), Set.of()));
        ops.put("readiness", new Access(Set.of("view.readinessCheck"), Set.of()));
        ops.put("configuration", new Access(Set.of("config.revision", "config.publishedVersion", "config.draft",
                "config.published", "view.publishedHistory", "history.version", "history.descriptorVersion",
                "history.bindings", "history.createdBy", "history.createdAt", "history.updatedBy", "history.updatedAt", "history.createdByName", "history.updatedByName",
                "config.createdBy", "config.createdAt", "config.updatedBy", "config.updatedAt", "config.createdByName", "config.updatedByName"), Set.of()));
        ops.put("save", new Access(Set.of(), saveWritable));
        ops.put("publish", new Access(Set.of(), Set.of("revision")));
        ops.put("executePlatformCommand", new Access(Set.of("view.executionResult"), Set.of(
                "objectType", "objectId", "operationCode", "operationId", "basisVersion", "command.*")));
        ops.put("inspectOperation", new Access(Set.of("view.diagnosticsCheck"), Set.of()));
        ops.put("resolveIntegration", new Access(Set.of(
                "resolution.id", "resolution.tenantId", "resolution.objectType", "resolution.objectId",
                "resolution.basisVersion", "resolution.configurationVersion", "resolution.definitionId",
                "resolution.definitionVersion", "resolution.facts", "resolution.operationCode",
                "resolution.service", "resolution.sceneCode", "resolution.dataContract"), Set.of(
                "objectType", "operationCode", "objectId", "basisVersion", "facts.*")));
        ops.put("contracts", new Access(Set.of("view.interactionContract"), Set.of()));
        ops.put("printScenes", new Access(Set.of("view.printScene"), Set.of()));
        ops.put("workflowOptions", new Access(Set.of("view.workflowOption"), Set.of()));

        return new ObjectFieldModel(f, ops);
    }

    private static void put(Map<String, Field> f, String key, String type, String source) {
        if (f.putIfAbsent(key, new Field(type, source)) != null) {
            throw new IllegalStateException("重复的 BusinessObject 字段声明：" + key);
        }
    }

    private static void audit(Map<String, Field> f, String prefix, String table) {
        put(f, prefix + ".createdBy", "UUID", table + ".created_by，可信创建账号 UUID，禁止客户端指定");
        put(f, prefix + ".createdAt", "TIMESTAMP", table + ".created_at，数据库 UTC 创建时间");
        put(f, prefix + ".updatedBy", "UUID", table + ".updated_by，可信最后修改账号 UUID，禁止客户端指定");
        put(f, prefix + ".updatedAt", "TIMESTAMP", table + ".updated_at，数据库 UTC 最后修改时间");
    }

    private static void putBindingFields(Map<String, Field> f, String prefix) {
        put(f, prefix + "id", "UUID", "Binding.id，策略绑定唯一标识 UUID");
        put(f, prefix + "name", "TEXT", "Binding.name，策略绑定显示名称");
        put(f, prefix + "definitionId", "TEXT", "Binding.definitionId，工作流定义标识");
        put(f, prefix + "definitionVersion", "INTEGER", "Binding.definitionVersion，工作流定义版本");
        put(f, prefix + "conditions.field", "TEXT", "Binding.conditions.field，路由条件业务事实字段键");
        put(f, prefix + "conditions.operator", "ENUM", "Binding.conditions.operator，路由条件比较符");
        put(f, prefix + "conditions.value", "TEXT", "Binding.conditions.value，路由条件比较值");
        put(f, prefix + "operationCode", "TEXT", "Binding.operationCode，绑定的业务操作编码");
        put(f, prefix + "service", "ENUM", "Binding.service，能力服务类型 BUSINESS/WORKFLOW/PRINT");
        put(f, prefix + "operationId", "TEXT", "Binding.operationId，关联页面操作标识");
        put(f, prefix + "sceneCode", "TEXT", "Binding.sceneCode，打印场景编码");
    }

    private static void putBranchFields(Map<String, Field> f, String prefix) {
        put(f, prefix + "slot", "TEXT", "Branch.slot，分支槽位标识");
        put(f, prefix + "field", "TEXT", "Branch.field，条件判断字段键");
        put(f, prefix + "operator", "ENUM", "Branch.operator，条件操作符");
        put(f, prefix + "expected", "TEXT", "Branch.expected，条件期望值");
        put(f, prefix + "target", "TEXT", "Branch.target，目标业务对象编码");
        put(f, prefix + "action", "TEXT", "Branch.action，目标操作编码");
        put(f, prefix + "targetVersion", "INTEGER", "Branch.targetVersion，目标契约版本");
        put(f, prefix + "mapping.*", "TEXT", "Branch.mapping，受控字段映射键值");
        put(f, prefix + "codeSuffix", "TEXT", "Branch.codeSuffix，编码后缀");
        put(f, prefix + "nameSuffix", "TEXT", "Branch.nameSuffix，名称后缀");
        put(f, prefix + "stage", "INTEGER", "Branch.stage，编排阶段序号");
        put(f, prefix + "compensate", "BOOLEAN", "Branch.compensate，是否启用失败补偿");
    }

    private static void putLinkInputFields(Map<String, Field> f, String prefix) {
        put(f, prefix + "requestId", "UUID", "LinkInput.requestId，幂等请求键 UUID");
        put(f, prefix + "templateId", "UUID", "LinkInput.templateId，所选执行模板 UUID");
        put(f, prefix + "identity", "TEXT", "LinkInput.identity，目标现场标识");
        put(f, prefix + "identifier", "TEXT", "LinkInput.identifier，来源识别标识");
    }
}
