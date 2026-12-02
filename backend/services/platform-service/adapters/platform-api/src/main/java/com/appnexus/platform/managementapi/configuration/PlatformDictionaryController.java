package com.appnexus.platform.managementapi.configuration;

import com.appnexus.contracts.operation.EndpointPolicy;
import com.appnexus.contracts.operation.OperationBinding;
import com.appnexus.contracts.operation.RecordAuditSource;
import com.appnexus.platform.configuration.DictionaryManagement;
import com.appnexus.platform.configuration.PlatformDictionaryManagement;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.Dictionary;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.Item;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 平台共享字典维护入口，操作者从服务端认证会话获取。 */
@RestController
@EndpointPolicy(EndpointPolicy.Domain.PLATFORM_ADMINISTRATION)
@RequestMapping("/bff/platform/dictionaries")
public final class PlatformDictionaryController {
    private final PlatformDictionaryManagement dictionaries;

    /** @param dictionaries 已接入统一平台权限的字典用例 */
    public PlatformDictionaryController(PlatformDictionaryManagement dictionaries) {
        this.dictionaries = dictionaries;
    }

    /** @param authentication 可信平台认证主体 @return 共享字典目录 */
    @GetMapping
    @RecordAuditSource(table="platform_dictionary", tenant=false)
    @OperationBinding(id="PlatformDictionary.list", reference=true, enforceDeclaredPermission=true)
    public List<Dictionary> list(Authentication authentication) {
        return dictionaries.dictionaries(UUID.fromString(authentication.getName()));
    }

    /** @param authentication 可信平台认证主体 @param id 字典 UUID @return 指定字典的基础项 */
    @GetMapping("/{id}/items")
    @RecordAuditSource(table="platform_dictionary_item", tenant=false)
    @OperationBinding(id="PlatformDictionary.items", reference=true, enforceDeclaredPermission=true)
    public List<Item> items(Authentication authentication, @PathVariable UUID id) {
        return dictionaries.items(UUID.fromString(authentication.getName()), id);
    }
    /** 修改平台默认名称，调用者须具备基础项更新权限；成功后明细可重新读取最新版本。 */
    @PutMapping("/{id}/items/{itemId}/name")
    @OperationBinding(id="PlatformDictionary.renameItem", reference=true, enforceDeclaredPermission=true)
    public ResponseEntity<Void> renameItem(Authentication authentication, @PathVariable UUID id,
            @PathVariable UUID itemId, @RequestBody PlatformDictionaryManagement.RenameItem input) {
        dictionaries.renameItem(UUID.fromString(authentication.getName()), id, itemId, input);
        return ResponseEntity.noContent().build();
    }
    /** 新建共享字典及同事务租户容器，稳定编码使用统一校验。 */
    @PostMapping
    @OperationBinding(id="PlatformDictionary.create", reference=true, enforceDeclaredPermission=true)
    public Dictionary create(Authentication authentication, @RequestBody DictionaryManagement.CreateDictionary input) {
        return dictionaries.createDictionary(UUID.fromString(authentication.getName()), input);
    }

    /** 新建共享基础项或子项，任一适用租户编码或值冲突时撤销整个请求。 */
    @PostMapping("/{id}/items")
    @OperationBinding(id="PlatformDictionary.createItem", reference=true, enforceDeclaredPermission=true)
    public Item createItem(Authentication authentication, @PathVariable UUID id,
            @RequestBody DictionaryManagement.CreateItem input) {
        return dictionaries.createItem(UUID.fromString(authentication.getName()), id, input);
    }
    /** 启停共享字典，历史及租户投影由同一事务维护。 */
    @PutMapping("/{id}/status")
    @OperationBinding(id="PlatformDictionary.setStatus", reference=true, enforceDeclaredPermission=true)
    public ResponseEntity<Void> setStatus(Authentication authentication,@PathVariable UUID id,
            @RequestBody PlatformDictionaryManagement.StatusCommand input) {
        dictionaries.setDictionaryStatus(UUID.fromString(authentication.getName()),id,input);
        return ResponseEntity.noContent().build();
    }

    /** 启停基础项，稳定业务值和历史引用不变。 */
    @PutMapping("/{id}/items/{itemId}/status")
    @OperationBinding(id="PlatformDictionary.setItemStatus", reference=true, enforceDeclaredPermission=true)
    public ResponseEntity<Void> setItemStatus(Authentication authentication,@PathVariable UUID id,@PathVariable UUID itemId,
            @RequestBody PlatformDictionaryManagement.StatusCommand input) {
        dictionaries.setItemStatus(UUID.fromString(authentication.getName()),id,itemId,input);
        return ResponseEntity.noContent().build();
    }

    /** @param page 页码默认1 @param size 每页默认20，最多100条 @param itemId 空表示查询共享字典历史 */
    @GetMapping("/{id}/status-history")
    @OperationBinding(id="PlatformDictionary.readStatusHistory", reference=true, enforceDeclaredPermission=true)
    public PlatformDictionaryManagement.StatusHistoryPage statusHistory(Authentication authentication,@PathVariable UUID id,
            @RequestParam(required=false) UUID itemId,@RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="20") int size) {
        return dictionaries.statusHistory(UUID.fromString(authentication.getName()),id,itemId,page,size);
    }
}
