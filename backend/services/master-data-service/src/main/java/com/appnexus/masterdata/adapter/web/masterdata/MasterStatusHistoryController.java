package com.appnexus.masterdata.adapter.web.masterdata;

import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditNames;
import com.appnexus.masterdata.api.masterdata.StatusHistory.Page;
import com.appnexus.masterdata.api.masterdata.StatusHistory.Subject;
import com.appnexus.masterdata.application.masterdata.StatusHistoryQuery;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

/** 主数据启停历史只读入口；路由绑定对象声明，不接受客户端提交对象类型或租户。 */
@RestController
@RequestMapping("/api/master-data")
public final class MasterStatusHistoryController {
    private final StatusHistoryQuery query;
    private final tools.jackson.databind.json.JsonMapper json;
    private final java.util.Map<String,com.appnexus.contracts.businessobject.ObjectFieldModel> models;

    /**
     * @param query 完成同一主档范围授权的历史查询
     * @param json 应用输出映射器，在授权后投影历史行
     * @param providers 已接入历史字段模型的原对象声明，子资源复用同一所有者
     */
    public MasterStatusHistoryController(StatusHistoryQuery query,tools.jackson.databind.json.JsonMapper json,
            @org.springframework.beans.factory.annotation.Qualifier("masterRecordHistory")
            java.util.List<com.appnexus.contracts.businessobject.BusinessObjects.Provider> providers) {
        this.query=query;
        this.json=json;
        this.models=providers.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                provider->provider.descriptor().objectType(),provider->provider.fieldModel().orElseThrow()));
    }

    private Object projected(HttpServletRequest request,Subject subject,String id,int page,int size,String operation){
        String owner=subject.code.split("\\.",2)[0];
        var model=java.util.Objects.requireNonNull(models.get(owner),"主档历史缺少字段模型");
        var access=java.util.Objects.requireNonNull(model.operations().get(operation),"主档历史缺少操作约束");
        var result=list(request,subject,id,page,size);
        var rows=result.rows().stream().map(row->access.project(json.convertValue(row,java.util.Map.class),"history.")).toList();
        return java.util.Map.of("rows",rows,"total",result.total());
    }
    private Page list(HttpServletRequest request, Subject subject, String id, int page, int size) {
        var context = (VerifiedTenantContext) request.getAttribute(VerifiedTenantContext.class.getName());
        return query.list(context, subject, id, page, size);
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/person/{id}/status-history")
    @OperationBinding(id="Person.readStatusHistory", reference=true, enforceDeclaredPermission=true)
    public Object person(HttpServletRequest request, @PathVariable String id,
                       @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.PERSON,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/partner/{id}/status-history")
    @OperationBinding(id="BusinessPartner.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object partner(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.PARTNER,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/warehouse/{id}/status-history")
    @OperationBinding(id="Warehouse.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object warehouse(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.WAREHOUSE,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/storage-area/{id}/status-history")
    @OperationBinding(id="StorageArea.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object storage_area(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.STORAGE_AREA,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/storage-location/{id}/status-history")
    @OperationBinding(id="StorageLocation.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object storage_location(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.STORAGE_LOCATION,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/country-region/{id}/status-history")
    @OperationBinding(id="CountryRegion.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object country_region(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.COUNTRY_REGION,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/subdivision/{id}/status-history")
    @OperationBinding(id="Subdivision.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object subdivision(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.SUBDIVISION,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/product-category/{id}/status-history")
    @OperationBinding(id="ProductCategory.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object product_category(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.CATEGORY,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/product-unit/{id}/status-history")
    @OperationBinding(id="ProductUnit.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object product_unit(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.UNIT,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/product-attribute/groups/{id}/status-history")
    @OperationBinding(id="ProductAttribute.readGroupStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object groups(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.ATTRIBUTE_GROUP,id,page,size,"readGroupStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/product-attribute/{id}/status-history")
    @OperationBinding(id="ProductAttribute.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object product_attribute(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.ATTRIBUTE,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/product-template/{id}/status-history")
    @OperationBinding(id="ProductTemplate.readStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object product_template(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.TEMPLATE,id,page,size,"readStatusHistory");
    }

    /** 读取目标的启停历史；page 从 1 开始，size 为每页 1–100 条。 */
    @RecordAuditNames(paths={"rows"})
    @GetMapping("/product-unit/conversions/{id}/status-history")
    @OperationBinding(id="ProductUnit.readConversionStatusHistory", reference=true, enforceDeclaredPermission = true)
    public Object conversions(HttpServletRequest request, @PathVariable String id,
                         @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return projected(request,Subject.CONVERSION,id,page,size,"readConversionStatusHistory");
    }
}
