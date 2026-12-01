package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.configuration.ErrorMessageManagement;
import com.appnexus.platform.configuration.ErrorMessageManagement.*;
import java.util.List;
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

    /** @param messages 经统一平台准入的异常文案用例 */
    public ErrorMessageController(ErrorMessageManagement messages) { this.messages = messages; }

    /** @return 已登记错误、当前草稿和发布历史 */
    @GetMapping
    @OperationBinding(id="ErrorMessage.list",reference=true,enforceDeclaredPermission=true)
    public List<Entry> list(Authentication authentication,
            @RequestParam(required=false) String code,@RequestParam(defaultValue="false") boolean summary) {
        return messages.list(actor(authentication),code,summary);
    }

    /** @return 保存后的草稿版本 */
    @PutMapping("/{code}/draft")
    @OperationBinding(id="ErrorMessage.save",reference=true,enforceDeclaredPermission=true)
    public Draft save(Authentication authentication,@PathVariable String code,@RequestBody Draft draft) {
        return messages.save(actor(authentication),code,draft);
    }

    /** @return 使用安全样值渲染的中英文预览 */
    @PostMapping("/{code}/preview")
    @OperationBinding(id="ErrorMessage.preview",reference=true,enforceDeclaredPermission=true)
    public Templates preview(Authentication authentication,@PathVariable String code,@RequestBody Templates templates) {
        return messages.preview(actor(authentication),code,templates);
    }

    /** @param version 待发布的草稿并发版本 */
    @PostMapping("/{code}/publish")
    @OperationBinding(id="ErrorMessage.publish",reference=true,enforceDeclaredPermission=true)
    public ResponseEntity<Void> publish(Authentication authentication,@PathVariable String code,@RequestParam long version) {
        messages.publish(actor(authentication),code,version);
        return ResponseEntity.noContent().build();
    }

    /** @param rollback 指定当前并发版本和要恢复的历史版本 */
    @PostMapping("/{code}/rollback")
    @OperationBinding(id="ErrorMessage.rollback",reference=true,enforceDeclaredPermission=true)
    public ResponseEntity<Void> rollback(Authentication authentication,@PathVariable String code,@RequestBody Rollback rollback) {
        messages.rollback(actor(authentication),code,rollback);
        return ResponseEntity.noContent().build();
    }

    private static UUID actor(Authentication authentication) { return UUID.fromString(authentication.getName()); }
}
