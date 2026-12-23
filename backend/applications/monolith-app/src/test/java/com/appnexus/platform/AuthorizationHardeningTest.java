package com.appnexus.platform;

import com.appnexus.contracts.businessobject.BusinessObjects;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.platform.authorization.*;
import com.appnexus.platform.persistence.platformscope.*;
import com.appnexus.platform.security.EndpointOperationInterceptor;
import com.appnexus.platform.security.operation.OperationRegistry;
import com.appnexus.platform.tenant.VerifiedTenantContext;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 权限体系 P0/P1 加固单测：覆盖角色关联主体分页、拦截器多权限/空权限 Fail-Closed、
 * 数值列脱敏投影、写侧防篡改与防占位符回写，以及单请求内字段策略复用。
 */
class AuthorizationHardeningTest {
    @AfterEach
    void cleanupRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    public record CostRecord(String phone, BigDecimal unitCost, String label) {}

    private static DataAccessCatalog costCatalog() {
        var descriptor = new BusinessObjects.Descriptor("CostFixture", "成本夹具", "Cost fixture", "test", 1,
                BusinessObjects.Category.MASTER_DATA, List.of(), List.of(),
                new BusinessObjects.DataAccess("TENANT", List.of(
                        new BusinessObjects.DataResource("test.cost", "", "成本", "Cost", List.of(
                                new BusinessObjects.DataField("phone", "电话", "Phone", "PHONE", Set.of("READ_ONLY", "MASKED", "HIDDEN")),
                                new BusinessObjects.DataField("unitCost", "单价", "Unit cost", "AMOUNT", Set.of("READ_ONLY", "MASKED", "HIDDEN"))
                        ), CostRecord.class.getName())), Map.of()));
        return DataAccessCatalog.fromObjects(List.of(() -> descriptor));
    }

    @Test
    void fieldProtectionSupportsNumericMaskingWriteGuardAndRequestScopedMemoization() {
        var mapper = mock(FieldProtectionMapper.class);
        UUID account = UUID.randomUUID(), tenant = UUID.randomUUID(), member = UUID.randomUUID();
        var subject = AccessAuthorization.Subject.tenant(account, tenant, member);
        when(mapper.tenant(account.toString(), tenant.toString(), member.toString(), "test.cost")).thenReturn(List.of(
                Map.of("field_code", "phone", "display_mode", "MASKED"),
                Map.of("field_code", "unitCost", "display_mode", "MASKED")
        ));
        var protection = new MyBatisFieldProtection(mapper, costCatalog());

        // 1. 单次只读 HTTP GET 请求内多次读取 restrictions 只查库一次，写请求与新请求始终直读权威库。
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest("GET", "/api/test/cost")));
        assertThat(protection.restrictions(subject, "test.cost")).containsEntry("unitCost", FieldSecurity.Mode.MASKED);
        assertThat(protection.restrictions(subject, "test.cost")).containsEntry("phone", FieldSecurity.Mode.MASKED);
        verify(mapper, times(1)).tenant(account.toString(), tenant.toString(), member.toString(), "test.cost");

        // 2. 数值型 MASKED 在 projectWithMetadata 中置空并标记 maskedFields，不破坏数值 JSON 契约；自动 record 投影同样安全置空。
        var projected = protection.projectWithMetadata(subject, "test.cost",
                Map.of("phone", "13812348000", "unitCost", new BigDecimal("99.50")));
        assertThat(projected.values().get("phone")).isEqualTo("138****8000");
        assertThat(projected.values().get("unitCost")).isNull();
        assertThat(projected.maskedFields()).containsExactlyInAnyOrder("phone", "unitCost");

        var protectedRecord = protection.protect(subject, new CostRecord("13812348000", new BigDecimal("99.50"), "ok"));
        assertThat(protectedRecord.phone()).isEqualTo("138****8000");
        assertThat(protectedRecord.unitCost()).isNull();
        assertThat(protectedRecord.label()).isEqualTo("ok");

        // 3. 写侧门禁：拒绝修改受限字段、拒绝回写脱敏占位符，未提交受限字段允许缺省保留。
        assertThatCode(() -> protection.assertWritable(subject, "test.cost",
                Map.of("label", "new"), Map.of("phone", "13812348000", "unitCost", new BigDecimal("99.50"))))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> protection.assertWritable(subject, "test.cost",
                Map.of("phone", "138****8000"), Map.of("phone", "13812348000")))
                .isInstanceOf(SecurityException.class).hasMessage("DATA_FIELD_WRITE_DENIED");
        assertThatThrownBy(() -> protection.assertWritable(subject, "test.cost",
                Map.of("unitCost", new BigDecimal("10.00")), Map.of("unitCost", new BigDecimal("99.50"))))
                .isInstanceOf(SecurityException.class).hasMessage("DATA_FIELD_WRITE_DENIED");

        // 4. 写请求（POST）与新 GET 请求均重新查库，确保绝不跨请求或跨写操作缓存。
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest("POST", "/api/test/cost")));
        protection.restrictions(subject, "test.cost");
        protection.restrictions(subject, "test.cost");
        verify(mapper, times(3)).tenant(account.toString(), tenant.toString(), member.toString(), "test.cost");

        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest("GET", "/api/test/cost")));
        protection.restrictions(subject, "test.cost");
        verify(mapper, times(4)).tenant(account.toString(), tenant.toString(), member.toString(), "test.cost");
    }

    @Test
    void roleMembersEndpointLogicRejectsCrossTenantOrMissingRoleAndEscapesLike() {
        var mapper = mock(SubjectRoleMapper.class);
        var snapshots = mock(MemberAuthorizationMapper.class);
        var events = mock(AuthorityEvents.class);
        var sqlGate = mock(ScopedWriteGate.class);
        var service = new MyBatisSubjectRoleManagement(mapper, snapshots, events, sqlGate);

        UUID actor = UUID.randomUUID(), tenant = UUID.randomUUID(), actorMember = UUID.randomUUID(), role = UUID.randomUUID(), member = UUID.randomUUID();
        var context = new RoleManagement.Context(actor, tenant, actorMember);
        when(mapper.tenantAdministrator(actor.toString(), tenant.toString(), actorMember.toString())).thenReturn(true);
        when(mapper.tenantRoleExists(tenant.toString(), role.toString())).thenReturn(false);

        assertThatThrownBy(() -> service.roleMembers(context, role, "", 1, 20))
                .isInstanceOf(RoleManagementException.class)
                .extracting(ex -> ((RoleManagementException) ex).code()).isEqualTo("ROLE_SCOPE_NOT_FOUND");

        when(mapper.tenantRoleExists(tenant.toString(), role.toString())).thenReturn(true);
        when(mapper.countRoleMembers(tenant.toString(), role.toString(), "%a\\%\\_b%")).thenReturn(1L);
        when(mapper.roleMembers(tenant.toString(), role.toString(), "%a\\%\\_b%", 0, 20)).thenReturn(List.of(
                Map.of("id", member.toString(), "name", "Alice", "detail", "alice", "enabled", 1, "inherit_data_scope", 0)
        ));

        var page = service.roleMembers(context, role, "a%_b", 1, 20);
        assertThat(page.total()).isEqualTo(1L);
        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(member);
            assertThat(item.enabled()).isTrue();
            assertThat(item.inheritDataScope()).isFalse();
        });
    }

    static class MultiPermissionDummyController {
        @OperationBinding(id = "BizOrder.approve", reference = true, enforceDeclaredPermission = true)
        public void execute() {}
    }

    @Test
    void interceptorEnforcesDeclaredPermissionThroughRealOperationRegistry() throws Exception {
        var handler = new HandlerMethod(new MultiPermissionDummyController(),
                MultiPermissionDummyController.class.getMethod("execute"));
        var mappings = new org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping() {
            @Override
            public Map<org.springframework.web.servlet.mvc.method.RequestMappingInfo, HandlerMethod> getHandlerMethods() {
                return Map.of(
                        org.springframework.web.servlet.mvc.method.RequestMappingInfo
                                .paths("/api/biz/orders/approve")
                                .methods(org.springframework.web.bind.annotation.RequestMethod.POST)
                                .build(),
                        handler
                );
            }
        };
        BusinessObjects.Provider businessProvider = () -> new BusinessObjects.Descriptor(
                "BizOrder", "业务单据", "Biz order", "test", 1,
                BusinessObjects.Category.MASTER_DATA, List.of(),
                List.of(com.appnexus.contracts.businessobject.DedicatedOperations.operation(
                        "BizOrder", "approve", "审批", "Approve", "biz.order:approve",
                        new BusinessObjects.PageOperation("biz/orders", "/biz/orders", "审批", "Approve", "POST", "/api/biz/orders/approve"))),
                new BusinessObjects.DataAccess("TENANT", List.of(
                        new BusinessObjects.DataResource("biz.order", "", "业务单据", "Biz order", List.of())), Map.of()));
        var registry = new OperationRegistry(mappings, List.of(businessProvider));
        ObjectProvider<OperationRegistry> provider = new ObjectProvider<>() {
            @Override public OperationRegistry getObject() { return registry; }
            @Override public OperationRegistry getObject(Object... args) { return registry; }
            @Override public OperationRegistry getIfAvailable() { return registry; }
            @Override public OperationRegistry getIfUnique() { return registry; }
        };
        var granted = new HashSet<String>();
        AccessAuthorization auth = (subject, permission) -> granted.contains(permission);
        var interceptor = new EndpointOperationInterceptor(auth, provider);

        UUID account = UUID.randomUUID(), tenant = UUID.randomUUID(), member = UUID.randomUUID();
        var request = new MockHttpServletRequest("POST", "/api/biz/orders/approve");
        request.setAttribute(VerifiedTenantContext.class.getName(), new VerifiedTenantContext(account, tenant, member, 1L));
        var deniedResponse = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(request, deniedResponse, handler)).isFalse();
        assertThat(deniedResponse.getStatus()).isEqualTo(403);

        granted.add("biz.order:approve");
        var okResponse = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(request, okResponse, handler)).isTrue();
    }
}
