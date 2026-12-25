package com.appnexus.platform.managementapi.administration;

import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.authorization.*;
import com.appnexus.platform.security.AccountSettingsController;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * 租户用户组（支持按组/部门批量授角色）管理 BFF；
 * 所有操作均强制通过 OperationBinding 与租户管理权复核，禁止客户端指定租户或伪造身份。
 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.AUTHORIZATION_MANAGEMENT)
public class SubjectGroupController {
    private final SubjectGroupManagement groups;

    public SubjectGroupController(SubjectGroupManagement groups) {
        this.groups = groups;
    }

    /** 新建用户组请求体。 */
    public record CreateInput(String code, String name, String description, UUID organizationId) {
        SubjectGroupManagement.Create command() {
            return new SubjectGroupManagement.Create(code, name, description, organizationId);
        }
    }

    /** 更新用户组基础信息请求体。 */
    public record UpdateInput(String name, String description, UUID organizationId, long version) {
        SubjectGroupManagement.Update command() {
            return new SubjectGroupManagement.Update(name, description, organizationId, version);
        }
    }

    /** 启停用户组请求体。 */
    public record StatusInput(boolean enabled, long version, String reason) {}

    /** 删除用户组请求体。 */
    public record DeleteInput(long version, String reason) {}

    /** 替换用户组成员或角色集合请求体。 */
    public record ReplaceIdsInput(Set<UUID> ids, long version, String reason) {}

    /** 分页查询当前租户用户组。 */
    @OperationBinding(id = "SubjectGroup.list", reference = true, enforceDeclaredPermission = true)
    @GetMapping("/api/access/groups")
    public ResponseEntity<SubjectGroupManagement.GroupPage> list(
            Authentication auth, HttpServletRequest request,
            @RequestParam(defaultValue = "") String query,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return ok(() -> groups.list(tenant(auth, request), query, enabled, page, pageSize));
    }

    /** 读取指定用户组详情（含已绑定的成员与角色集合）。 */
    @OperationBinding(id = "SubjectGroup.read", reference = true, enforceDeclaredPermission = true)
    @GetMapping("/api/access/groups/{id}")
    public ResponseEntity<SubjectGroupManagement.GroupDetail> detail(
            Authentication auth, HttpServletRequest request, @PathVariable UUID id) {
        return ok(() -> groups.detail(tenant(auth, request), id));
    }

    /** 在当前租户新建用户组。 */
    @OperationBinding(id = "SubjectGroup.create", reference = true, enforceDeclaredPermission = true)
    @PostMapping("/api/access/groups")
    public ResponseEntity<SubjectGroupManagement.Group> create(
            Authentication auth, HttpServletRequest request, @RequestBody CreateInput input) {
        return ok(() -> groups.create(tenant(auth, request), Objects.requireNonNull(input).command()));
    }

    /** 更新用户组基础信息及可选关联组织。 */
    @OperationBinding(id = "SubjectGroup.update", reference = true, enforceDeclaredPermission = true)
    @PutMapping("/api/access/groups/{id}")
    public ResponseEntity<SubjectGroupManagement.Group> update(
            Authentication auth, HttpServletRequest request, @PathVariable UUID id, @RequestBody UpdateInput input) {
        return ok(() -> groups.update(tenant(auth, request), id, Objects.requireNonNull(input).command()));
    }

    /** 启用或停用用户组（停用后该组授予的角色权限立即失效）。 */
    @OperationBinding(id = "SubjectGroup.setStatus", reference = true, enforceDeclaredPermission = true)
    @PatchMapping("/api/access/groups/{id}/status")
    public ResponseEntity<SubjectGroupManagement.Group> setStatus(
            Authentication auth, HttpServletRequest request, @PathVariable UUID id, @RequestBody StatusInput input) {
        return ok(() -> groups.setEnabled(tenant(auth, request), id, input.version(), input.enabled(), input.reason()));
    }

    /** 删除用户组并清理成员与角色关联。 */
    @OperationBinding(id = "SubjectGroup.delete", reference = true, enforceDeclaredPermission = true)
    @PostMapping("/api/access/groups/{id}/delete")
    public ResponseEntity<Void> delete(
            Authentication auth, HttpServletRequest request, @PathVariable UUID id, @RequestBody DeleteInput input) {
        return empty(() -> groups.delete(tenant(auth, request), id, input.version(), input.reason()));
    }

    /** 全量替换用户组成员集合。 */
    @OperationBinding(id = "SubjectGroup.replaceMembers", reference = true, enforceDeclaredPermission = true)
    @PutMapping("/api/access/groups/{id}/members")
    public ResponseEntity<SubjectGroupManagement.GroupDetail> replaceMembers(
            Authentication auth, HttpServletRequest request, @PathVariable UUID id, @RequestBody ReplaceIdsInput input) {
        return ok(() -> groups.replaceMembers(tenant(auth, request), id, input.version(), input.ids(), input.reason()));
    }

    /** 全量替换用户组关联角色集合。 */
    @OperationBinding(id = "SubjectGroup.replaceRoles", reference = true, enforceDeclaredPermission = true)
    @PutMapping("/api/access/groups/{id}/roles")
    public ResponseEntity<SubjectGroupManagement.GroupDetail> replaceRoles(
            Authentication auth, HttpServletRequest request, @PathVariable UUID id, @RequestBody ReplaceIdsInput input) {
        return ok(() -> groups.replaceRoles(tenant(auth, request), id, input.version(), input.ids(), input.reason()));
    }

    private RoleManagement.Context tenant(Authentication auth, HttpServletRequest request) {
        if (!(request.getAttribute(VerifiedTenantContext.class.getName()) instanceof VerifiedTenantContext ctx)) {
            throw AccountSettingsController.problem(HttpStatus.CONFLICT, "TENANT_REQUIRED", "请选择有效租户");
        }
        return new RoleManagement.Context(UUID.fromString(auth.getName()), ctx.tenantId(), ctx.memberId());
    }

    private <T> ResponseEntity<T> ok(Supplier<T> action) {
        return result(() -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(action.get()));
    }

    private ResponseEntity<Void> empty(Runnable action) {
        return result(() -> {
            action.run();
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        });
    }

    private <T> ResponseEntity<T> result(Supplier<ResponseEntity<T>> action) {
        try {
            return action.get();
        } catch (SecurityException denied) {
            throw AccountSettingsController.problem(HttpStatus.FORBIDDEN, "AUTHORIZATION_MANAGEMENT_DENIED", "无授权管理权限");
        } catch (RoleManagementException business) {
            HttpStatus status = business.code().endsWith("NOT_FOUND") ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT;
            throw AccountSettingsController.problem(status, business.code(), business.getMessage());
        } catch (DuplicateKeyException duplicate) {
            throw AccountSettingsController.problem(HttpStatus.CONFLICT, "SUBJECT_GROUP_CODE_EXISTS", "用户组编码已存在");
        } catch (DataIntegrityViolationException conflict) {
            throw AccountSettingsController.problem(HttpStatus.CONFLICT, "SUBJECT_GROUP_DATA_CONFLICT", "用户组数据约束冲突");
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw AccountSettingsController.problem(HttpStatus.BAD_REQUEST, "INVALID_AUTHORIZATION_INPUT", invalid.getMessage());
        }
    }
}
