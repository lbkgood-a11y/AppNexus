package com.appnexus.platform.managementapi.configuration;

import com.appnexus.contracts.businessobject.BusinessObjects.*;
import com.appnexus.contracts.businessobject.DedicatedOperations;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 平台共享字典的唯一对象声明，读取与维护按真实平台操作独立授权。 */
@Component
public final class PlatformDictionaryDeclaration implements Provider {
    /** @return 与平台 BFF 真实查询对应的对象和主从资源 */
    @Override public Descriptor descriptor() {
        var access = new DataAccess("PLATFORM", List.of(
            new DataResource("platform.dictionary", "", "共享字典", "Shared dictionaries", List.of()),
            new DataResource("platform.dictionary.item", "platform.dictionary", "基础字典项", "Base dictionary items", List.of())),
            Map.of());
        return new Descriptor("PlatformDictionary", "共享业务字典", "Shared business dictionaries", "configuration",
            5, Category.CONFIGURATION, List.of(), List.of(
                operation("list", "查询共享字典", "Read shared dictionaries", "GET", "", "read"),
                operation("items", "查询基础字典项", "Read base dictionary items", "GET", "/{id}/items", "read"),
                operation("create", "新增共享字典", "Create shared dictionary", "POST", "", "create"),
                operation("createItem", "新增基础项", "Create base dictionary item", "POST", "/{id}/items", "item_create"),
                operation("setStatus", "启停共享字典", "Change shared dictionary state", "PUT", "/{id}/status", "set_status"),
                operation("setItemStatus", "启停基础项", "Change base item state", "PUT", "/{id}/items/{itemId}/status", "set_status"),
                operation("readStatusHistory", "查看启停历史", "Read status history", "GET", "/{id}/status-history", "read"),
                operation("renameItem", "修改基础项默认名称", "Rename base dictionary item",
                    "PUT", "/{id}/items/{itemId}/name", "item_update")), access);
    }

    private static Operation operation(String code, String zh, String en, String method, String suffix, String action) {
        return DedicatedOperations.operation("PlatformDictionary", code, zh, en, "platform.dictionary:" + action,
            new PageOperation("platform/dictionaries", "/platform/dictionaries", zh, en, method,
                "/bff/platform/dictionaries" + suffix));
    }
}
