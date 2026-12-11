package com.appnexus.platform.appapi.configuration;

import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.configuration.AttachmentPolicies;
import com.appnexus.platform.security.AccountSettingsController;
import com.appnexus.contracts.operation.EndpointPolicy;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** 租户系统配置的附件策略入口，租户与操作账号来自可信会话。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.TENANT_BUSINESS)
@RequestMapping("/api/configuration/attachment-policies")
public final class AttachmentPolicyController {
    private final AttachmentPolicies policies;
    private final JsonMapper json;

    /** @param policies 租户附件规则用例 */
    public AttachmentPolicyController(AttachmentPolicies policies,JsonMapper json) {
        this.policies = policies;
        this.json = json;
    }

    /** 策略编辑请求；限额单位为字节，版本取上次查询结果。 */
    public record UpdateRule(Boolean enabled, Long maxBytes, Long version) {}

    /** @return 含停用类型的规则列表，禁止客户端缓存 */
    @OperationBinding(id="AttachmentUploadPolicy.list", reference = true, enforceDeclaredPermission=true)

    @GetMapping
    ResponseEntity<List<Map<String,Object>>> list(HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(policies.rules(AttachmentController.owner(request)).stream().map(rule->project("list",rule)).toList());
    }

    /** 按请求版本原子更新，冲突时提示重新加载。 */
    @OperationBinding(id="AttachmentUploadPolicy.update", reference = true, enforceDeclaredPermission=true)

    @PutMapping("/{typeKey}")
    ResponseEntity<Map<String,Object>> update(HttpServletRequest request, @PathVariable String typeKey,
                                                   @RequestBody Map<String,Object> body) {
        if(!AttachmentPolicyDeclaration.access("update").accepts(body,"")) throw invalid();
        UpdateRule input;
        try {input=json.convertValue(body,UpdateRule.class);}
        catch(IllegalArgumentException | tools.jackson.core.JacksonException failure){throw invalid();}
        if (input == null || input.enabled() == null || input.maxBytes() == null || input.version() == null) {
            throw AccountSettingsController.problem(HttpStatus.BAD_REQUEST,
                    "INVALID_ATTACHMENT_POLICY", "请填写附件规则状态、大小和版本");
        }
        try {
            var updated = policies.update(AttachmentController.owner(request), typeKey,
                    input.enabled(), input.maxBytes(), input.version());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(project("update",updated));
        } catch (ConcurrentModificationException e) {
            throw AccountSettingsController.problem(HttpStatus.CONFLICT,
                    "ATTACHMENT_POLICY_CHANGED", "附件规则已变更，请刷新后修改");
        } catch (IllegalArgumentException e) {
            throw AccountSettingsController.problem(HttpStatus.BAD_REQUEST,
                    "INVALID_ATTACHMENT_POLICY", e.getMessage());
        }
    }
    private Map<String,Object> project(String operation,AttachmentPolicies.Rule rule){
        return AttachmentPolicyDeclaration.access(operation).project(json.convertValue(rule,Map.class),"");
    }
    private org.springframework.web.ErrorResponseException invalid(){
        return AccountSettingsController.problem(HttpStatus.BAD_REQUEST,"INVALID_ATTACHMENT_POLICY","附件规则字段不正确");
    }}
