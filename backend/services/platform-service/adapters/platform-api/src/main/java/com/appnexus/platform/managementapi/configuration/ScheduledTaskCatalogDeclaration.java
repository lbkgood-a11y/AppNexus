package com.appnexus.platform.managementapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import static com.appnexus.contracts.businessobject.DedicatedOperations.operation;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 平台任务目录唯一对象声明，租户计划仍由原对象负责。 */
@Component
public final class ScheduledTaskCatalogDeclaration implements Provider {
    /** @return 平台维护及开放绑定操作与真实页面、HTTP 入口 */
    @Override
    public Descriptor descriptor() {
        return new Descriptor("ScheduledTaskCatalog", "任务目录", "Task catalog", "configuration", 1,
            Category.CONFIGURATION, List.of(), List.of(
                operation("ScheduledTaskCatalog", "list", "查看任务目录", "View task catalog", "platform.scheduledcatalog:read",
                    page("查看任务目录", "View task catalog", "GET", "")),
                operation("ScheduledTaskCatalog", "create", "创建目录项", "Create catalog entry", "platform.scheduledcatalog:manage",
                    page("创建目录项", "Create catalog entry", "POST", "")),
                operation("ScheduledTaskCatalog", "enable", "启停目录项", "Toggle catalog entry", "platform.scheduledcatalog:manage",
                    page("启停目录项", "Toggle catalog entry", "PUT", "/{id}/enabled")),
                operation("ScheduledTaskCatalog", "openTenants", "查看开放租户", "View open tenants", "platform.scheduledcatalog:read",
                    page("查看开放租户", "View open tenants", "GET", "/{id}/tenants")),
                operation("ScheduledTaskCatalog", "setTenantOpen", "维护租户开放", "Manage tenant access", "platform.scheduledcatalog:manage",
                    page("维护租户开放", "Manage tenant access", "PUT", "/{id}/tenants/{tenant}"))),
            new DataAccess("PLATFORM", List.of(new DataResource("platform.scheduledcatalog", "", "任务目录", "Task catalog", List.of())), Map.of()));
    }

    private static PageOperation page(String zh, String en, String method, String suffix) {
        return new PageOperation("platform/scheduled-catalog", "/platform/scheduled-catalog", zh, en, method,
            "/bff/platform/scheduled-catalog" + suffix);
    }
}
