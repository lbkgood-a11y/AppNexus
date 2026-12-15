package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.configuration.ErrorMessageManagement;
import com.appnexus.platform.configuration.ErrorMessageManagement.*;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** 平台错误文案专用 API；可信操作者只从权威认证获取。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.PLATFORM_ADMINISTRATION)
@RequestMapping("/bff/platform/error-messages")
public final class ErrorMessageController {
    private final ErrorMessageManagement messages;
    private final JsonMapper json;

    /** @param messages 经统一平台准入的异常文案用例 */
    public ErrorMessageController(ErrorMessageManagement messages,JsonMapper json) { this.messages = messages;this.json=json; }

    /** @return 已登记错误、当前草稿和发布历史 */
    @GetMapping
    @OperationBinding(id="ErrorMessage.list",reference=true,enforceDeclaredPermission=true)
    public List<Map<String,Object>> list(Authentication authentication,
            @RequestParam(required=false) String code,@RequestParam(defaultValue="false") boolean summary) {
        return messages.list(actor(authentication),code,summary).stream().map(entry->project("list",entry,"")).toList();
    }

    /** @return 保存后的草稿版本 */
    @PutMapping("/{code}/draft")
    @OperationBinding(id="ErrorMessage.save",reference=true,enforceDeclaredPermission=true)
    public Map<String,Object> save(Authentication authentication,@PathVariable String code,@RequestBody Map<String,Object> body) {
        var draft=bind("save",body,"draft.",Draft.class); return project("save",messages.save(actor(authentication),code,draft),"draft.");
    }

    /** @return 使用安全样值渲染的中英文预览 */
    @PostMapping("/{code}/preview")
    @OperationBinding(id="ErrorMessage.preview",reference=true,enforceDeclaredPermission=true)
    public Map<String,Object> preview(Authentication authentication,@PathVariable String code,@RequestBody Map<String,Object> body) {
        var templates=bind("preview",body,"draft.templates.",Templates.class); return project("preview",messages.preview(actor(authentication),code,templates),"preview.");
    }

    /** @param version 待发布的草稿并发版本 */
    @PostMapping("/{code}/publish")
    @OperationBinding(id="ErrorMessage.publish",reference=true,enforceDeclaredPermission=true)
    public ResponseEntity<Void> publish(Authentication authentication,@PathVariable String code,@RequestParam Map<String,String> query) {
        // CSRF 参数在安全过滤器中已处理，不属于业务字段。
        var fields=new java.util.LinkedHashMap<>(query);
        fields.remove("_csrf");
        if(!ErrorMessageDeclaration.access("publish").accepts(fields,"draft.")) throw invalid();
        long version;
        try { version=Long.parseLong(query.get("version")); } catch(NumberFormatException failure){throw invalid();}
        messages.publish(actor(authentication),code,version);
        return ResponseEntity.noContent().build();
    }

    /** @param rollback 指定当前并发版本和要恢复的历史版本 */
    @PostMapping("/{code}/rollback")
    @OperationBinding(id="ErrorMessage.rollback",reference=true,enforceDeclaredPermission=true)
    public ResponseEntity<Void> rollback(Authentication authentication,@PathVariable String code,@RequestBody Map<String,Object> body) {
        var access=ErrorMessageDeclaration.access("rollback");
        for(var key:body.keySet()){
            if(!("version".equals(key) && access.writable().contains("draft.version")
                    || "revision".equals(key) && access.writable().contains("history.version")))throw invalid();
        }
        messages.rollback(actor(authentication),code,convert(body,Rollback.class));
        return ResponseEntity.noContent().build();
    }

    private Map<String,Object> project(String operation,Object row,String prefix){
        return ErrorMessageDeclaration.access(operation).project(json.convertValue(row,Map.class),prefix);
    }
    private <T> T bind(String operation,Map<String,Object> input,String prefix,Class<T> type){
        if(!ErrorMessageDeclaration.access(operation).accepts(input,prefix))throw invalid();
        return convert(input,type);
    }
    private <T> T convert(Map<String,Object> input,Class<T> type){
        try{return json.convertValue(input,type);}
        catch(IllegalArgumentException | tools.jackson.core.JacksonException failure){throw invalid();}
    }
    private com.appnexus.error.AppException invalid(){return com.appnexus.error.AppException.of(ErrorMessageManagement.INVALID,Map.of());}

    private static UUID actor(Authentication authentication) { return UUID.fromString(authentication.getName()); }
}
