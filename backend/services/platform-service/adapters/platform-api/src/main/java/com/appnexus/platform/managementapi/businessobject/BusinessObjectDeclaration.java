package com.appnexus.platform.managementapi.businessobject;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 业务对象配置专用入口的唯一对象声明；业务校验与权限执行沿用原用例。 */
@Component
public final class BusinessObjectDeclaration implements Provider {
    /** @return 业务对象配置自有表字段来源与全部 31 个操作的读写上限 */
    @Override
    public java.util.Optional<com.appnexus.contracts.businessobject.ObjectFieldModel> fieldModel() {
        return java.util.Optional.of(BusinessObjectFieldModel.MODEL);
    }

    /** @return 已挂接到原页面及 API 的对象与操作契约 */
    @Override
    public Descriptor descriptor() {
        var tenant = new DataAccess("TENANT", List.of(
                new DataResource("business.object.configuration", "", "租户对象配置", "Tenant object configuration", List.of())), Map.of());
        var access = new DataAccess("PLATFORM", List.of(
                new DataResource("business.object.catalog", "", "业务对象目录", "Business object catalog", List.of())), Map.of(), List.of(), tenant);
        // v7 增加同对象事务发布，保留旧单项操作。
        return new Descriptor("BusinessObject", "业务对象配置", "Business Object", "configuration", 7, Category.CONFIGURATION, List.of(), List.of(
                dispatchOperation(),
                operation("BusinessObject","release","统一发布对象配置","Publish object configuration","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","统一发布对象配置","Publish object configuration","PUT","/api/business-objects/{type}/release")),
                operation("BusinessObject","traceOperations","追踪编排链路","Trace orchestration","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","追踪编排链路","Trace orchestration","GET","/api/business-objects/{type}/operation-plans/traces/{trace}")),
                operation("BusinessObject","operationPlans","读取并行操作编排","Read operation plans","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","读取并行操作编排","Read operation plans","GET","/api/business-objects/{type}/operation-plans")),
                operation("BusinessObject","publishOperations","发布并行操作编排","Publish operation plans","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","发布并行操作编排","Publish operation plans","PUT","/api/business-objects/{type}/operation-plans")),
                operation("BusinessObject","creationPlan","读取对象创建编排","Read creation plan","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","读取对象创建编排","Read creation plan","GET","/api/business-objects/{type}/creation-plan")),
                operation("BusinessObject","publishCreation","发布对象创建编排","Publish creation plan","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","发布对象创建编排","Publish creation plan","PUT","/api/business-objects/{type}/creation-plan")),
                operation("BusinessObject","studio","读取扩展及运行日志","Read extensions and runs","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","读取扩展及运行日志","Read extensions and runs","GET","/api/business-objects/{type}/studio")),
                operation("BusinessObject","configureStudio","维护扩展与协作开关","Configure extensions and link","business.object.configuration:manage",
                    new PageOperation("business-objects/index","/business-objects/workbench","维护扩展与协作开关","Configure extensions and link","PUT","/api/business-objects/{type}/studio")),
                operation("BusinessObject","recordOptions","读取原单补充属性","Read supplemental values","",
                    new PageOperation("business-objects/index","/business-objects/workbench","读取原单补充属性","Read supplemental values","GET","/api/business-objects/{type}/studio/{record}"),
                    new PageOperation("warehousing/inbound-notices","/warehousing/inbound-notices","入仓通知补充属性","Inbound notice supplemental fields","GET","/api/business-objects/{type}/studio/{record}")),
                operation("BusinessObject","saveAttribute","保存原单补充属性","Save supplemental value","",
                    new PageOperation("business-objects/index","/business-objects/workbench","保存原单补充属性","Save supplemental value","PUT","/api/business-objects/{type}/studio/{record}"),
                    new PageOperation("warehousing/inbound-notices","/warehousing/inbound-notices","入仓通知补充属性","Inbound notice supplemental fields","PUT","/api/business-objects/{type}/studio/{record}")),
                operation("BusinessObject","runLink","执行跨对象协作","Execute object link","",
                    new PageOperation("business-objects/index","/business-objects/workbench","执行跨对象协作","Execute object link","POST","/api/business-objects/{type}/studio/{record}/runs")),
                operation("BusinessObject", "relationships", "业务对象配置：查看入口关联", "View page relationships", "business.object.catalog:manage",
                        new PageOperation("platform/business-objects", "/platform/business-objects", "业务对象配置：查看入口关联", "View page relationships", "GET", "/bff/platform/business-objects/{type}/page-relationships")),
                operation("BusinessObject", "control", "业务对象配置：管控入口", "Control page entry", "business.object.catalog:manage",
                        new PageOperation("platform/business-objects", "/platform/business-objects", "业务对象配置：管控入口", "Control page entry", "PUT", "/bff/platform/business-objects/{type}/page-controls")),
                operation("BusinessObject","capabilities","读取平台能力目录","Read platform capabilities","business.object.catalog:manage",
                        new PageOperation("platform/business-objects","/platform/business-objects","读取平台能力目录","Read platform capabilities","GET","/bff/platform/business-objects/capabilities")),
                operation("BusinessObject","tenantCapabilities","读取租户能力目录","Read tenant capabilities","business.object.configuration:manage",
                        new PageOperation("business-objects/index","/business-objects/workbench","读取租户能力目录","Read tenant capabilities","GET","/api/business-objects/capabilities")),
                operation("BusinessObject", "catalog", "业务对象配置：查看目录", "View document registry", "business.object.catalog:manage",
                        new PageOperation("platform/business-objects", "/platform/business-objects", "业务对象配置：查看目录", "View document registry", "GET", "/bff/platform/business-objects")),
                operation("BusinessObject", "state", "业务对象配置：启停类型", "Change document state", "business.object.catalog:manage",
                        new PageOperation("platform/business-objects", "/platform/business-objects", "业务对象配置：启停类型", "Change document state", "PUT", "/bff/platform/business-objects/{type}/state")),
                operation("BusinessObject", "grants", "业务对象配置：查看租户授权", "View document grants", "business.object.catalog:manage",
                        new PageOperation("platform/business-objects", "/platform/business-objects", "业务对象配置：查看租户授权", "View document grants", "GET", "/bff/platform/business-objects/{type}/grants")),
                operation("BusinessObject", "grant", "业务对象配置：授予操作权限", "Grant document access", "business.object.catalog:manage",
                        new PageOperation("platform/business-objects", "/platform/business-objects", "业务对象配置：授予操作权限", "Grant document access", "PUT", "/bff/platform/business-objects/{type}/grants/{tenant}")),
                operation("BusinessObject", "tenantCatalog", "业务对象配置：查看已开放对象", "View document workbench", "business.object.configuration:manage",
                        new PageOperation("business-objects/index", "/business-objects/workbench", "业务对象配置：查看已开放对象", "View document workbench", "GET", "/api/business-objects")),
                operation("BusinessObject", "readiness", "业务对象配置：检查配置就绪", "Check readiness", "business.object.configuration:manage",
                        new PageOperation("business-objects/index", "/business-objects/workbench", "业务对象配置：检查配置就绪", "Check readiness", "GET", "/api/business-objects/{type}/readiness")),
                operation("BusinessObject", "configuration", "业务对象配置：查看配置", "View configuration", "business.object.configuration:manage",
                        new PageOperation("business-objects/index", "/business-objects/workbench", "业务对象配置：查看配置", "View configuration", "GET", "/api/business-objects/{type}/configuration")),
                operation("BusinessObject", "save", "业务对象配置：保存", "Save document configuration", "business.object.configuration:manage",
                        new PageOperation("business-objects/index", "/business-objects/workbench", "业务对象配置：保存", "Save document configuration", "PUT", "/api/business-objects/{type}/configuration")),
                operation("BusinessObject", "publish", "业务对象配置：发布", "Publish document configuration", "business.object.configuration:manage",
                        new PageOperation("business-objects/index", "/business-objects/workbench", "业务对象配置：发布", "Publish document configuration", "POST", "/api/business-objects/{type}/configuration:publish")),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("BusinessObject", "executePlatformCommand", "分发平台对象命令", "Dispatch platform object command", ""),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("BusinessObject", "inspectOperation", "诊断对象操作", "Inspect object operation", ""),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("BusinessObject", "resolveIntegration", "集成对象解析", "Resolve integration object", ""),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("BusinessObject", "contracts", "读取交互契约", "Read interaction contracts", "business.object.catalog:manage"),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("BusinessObject", "printScenes", "查询对象打印场景", "Read object print scenes", ""),
                com.appnexus.contracts.businessobject.DedicatedOperations.operation("BusinessObject", "workflowOptions", "查询对象流程候选", "Read object workflow options", "")), access);
    }

    /** 固定后台入口，不向菜单、HTTP 或任意公共命令开放。 */
    private Operation dispatchOperation(){
        var interaction=new com.appnexus.contracts.businessobject.InteractionContract("BusinessObject.dispatchOperation",1,
            "BusinessObject","dispatchOperation","消费操作编排","Deliver object action",
            com.appnexus.contracts.businessobject.InteractionContract.Trigger.SCHEDULE,List.of());
        return new Operation("dispatchOperation","消费操作编排","Deliver object action","system.businessobject:dispatch",
            "BusinessObject.dispatchOperation",null,List.of(),interaction);
    }
}
