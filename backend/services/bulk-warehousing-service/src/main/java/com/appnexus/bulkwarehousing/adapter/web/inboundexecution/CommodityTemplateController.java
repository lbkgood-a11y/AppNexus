package com.appnexus.bulkwarehousing.adapter.web.inboundexecution;

import java.util.Map;
import com.appnexus.contracts.businessobject.ObjectFieldModel;
import tools.jackson.databind.json.JsonMapper;
import com.appnexus.bulkwarehousing.api.inboundexecution.CommodityTemplates;
import com.appnexus.bulkwarehousing.api.inboundexecution.CommodityTemplates.*;
import com.appnexus.contracts.businessobject.BusinessObjects.Rejection;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditSource;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

/** 现有模板表的真实配置和发布入口。 */
@RestController
@RequestMapping(CommodityTemplates.PATH)
public final class CommodityTemplateController {
    private final CommodityTemplates templates;
    /** @param templates 受控发布用例 */
    public CommodityTemplateController(CommodityTemplates templates,ObjectFieldModel fields,JsonMapper json){
        this.templates=templates;this.fields=fields;this.json=json;
    }
    private final ObjectFieldModel fields;
    private final JsonMapper json;
    /** @return 加载已授权分页及总数 */
    @GetMapping
    @RecordAuditSource(table="bw_commodity_template",path="rows")
    @OperationBinding(id="BulkCommodityTemplate.list",reference=true, enforceDeclaredPermission = true)
    public ResponseEntity<Map<String,Object>> listCommodityTemplates(HttpServletRequest request,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize) {
        var result=templates.list(context(request),page,pageSize); return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("total",result.total(),"rows",result.rows().stream().map(row->output("list",row)).toList()));
    }
    /** @return 新草稿 */
    @PostMapping
    @OperationBinding(id="BulkCommodityTemplate.save",reference=true, enforceDeclaredPermission = true)
    public Map<String,Object> createCommodityTemplate(HttpServletRequest request,@RequestBody Map<String,Object> body){var input=bind("save",body,"draft.",CommodityTemplateDraft.class);
        return output("save",templates.create(context(request),input));}
    /** @return 更新后的未发布草稿 */
    @PutMapping("/{id}")
    @OperationBinding(id="BulkCommodityTemplate.save",reference=true, enforceDeclaredPermission = true)
    public Map<String,Object> updateCommodityTemplate(HttpServletRequest request,@PathVariable UUID id,@RequestBody Map<String,Object> body){
        var input=bind("save",body,"",CommodityTemplateEdit.class);
        return output("save",templates.update(context(request),id,input));
    }
    /** @return 发布后的当前版本 */
    @PostMapping("/{id}:publish")
    @OperationBinding(id="BulkCommodityTemplate.publish",reference=true, enforceDeclaredPermission = true)
    public Map<String,Object> publishCommodityTemplate(HttpServletRequest request,@PathVariable UUID id,@RequestBody Map<String,Object> body){
        var input=bind("publish",body,"",CommodityTemplatePublication.class);
        return output("publish",templates.publish(context(request),id,input));
    }
    private <T> T bind(String operation,Map<String,Object> raw,String prefix,Class<T> type){
        if(!fields.operations().get(operation).accepts(raw,prefix)) throw new Rejection(400,"INBOUND_TEMPLATE_CONFIG_INVALID");
        try{return json.convertValue(raw,type);}
        catch(IllegalArgumentException | tools.jackson.core.JacksonException failure){throw new Rejection(400,"INBOUND_TEMPLATE_CONFIG_INVALID");}
    }
    private Map<String,Object> output(String operation,CommodityTemplateVersion value){
        return fields.operations().get(operation).project(json.convertValue(value,Map.class),"");
    }
    private static VerifiedTenantContext context(HttpServletRequest request){
        if(request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext c)return c;
        throw new Rejection(403,"INBOUND_TEMPLATE_ACCESS_DENIED");
    }
    /** @return 统一查询、编辑或发布权限不足 */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ProblemDetail> denied(){
        return rejected(new Rejection(403,"INBOUND_TEMPLATE_ACCESS_DENIED"));
    }

    private ResponseEntity<ProblemDetail> rejected(Rejection ex){
        var problem=ProblemDetail.forStatus(ex.status());
        problem.setProperty("code",ex.getMessage());
        return ResponseEntity.status(ex.status()).cacheControl(CacheControl.noStore()).body(problem);
    }
}
