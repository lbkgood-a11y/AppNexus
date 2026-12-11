package com.appnexus.platform.configuration;

import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.configuration.internal.application.dictionary.PlatformDictionaryService;
import com.appnexus.platform.configuration.port.PlatformDictionaryRepository;
import com.appnexus.platform.configuration.port.TenantParameterTransaction;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 平台配置上下文的共享字典管理边界。用例复核可信操作者的统一平台权限。 */
public interface PlatformDictionaryManagement {
    /** 平台共享字典。编码用于业务绑定，版本用于并发维护，时间为数据库 UTC 时间。 */
    record Dictionary(UUID id, String code, String name, String description,
                      DictionaryManagement.Status status, int sortOrder, long version, Instant updatedAt) {}

    /** 平台基础项。业务值以字符串返回，上级项为空表示顶层。 */
    record Item(UUID id, UUID dictionaryId, UUID parentId, String code, String value, String name,
                String description, DictionaryManagement.Status status, int sortOrder, long version,
                Instant updatedAt) {}

    /** @param actor 服务端认证的平台账号 @return 已授权的共享目录，包含停用项所属的字典 */
    List<Dictionary> dictionaries(UUID actor);

    /**
     * 查询指定共享字典的完整基础项。
     * @param actor 服务端认证的平台账号
     * @param dictionaryId 服务端生成的共享字典标识
     * @return 基础项，包含停用项
     */
    List<Item> items(UUID actor, UUID dictionaryId);

    /** @param name 基础项默认名称，去除两端空白后 1–100 字符 @param version 当前项的并发版本 */
    record RenameItem(String name, Long version) {}

    /**
     * 修改默认显示名称，并在同一事务更新继承名称的租户关联项。
     * @param actor 服务端确认的平台账号
     * @param dictionaryId 共享字典标识
     * @param itemId 基础项标识
     * @param input 默认名称和并发版本
     */
    void renameItem(UUID actor, UUID dictionaryId, UUID itemId, RenameItem input);

    /**
     * 新建共享字典，并在同事务为现有租户建立字典容器。
     * @param actor 可信平台账号
     * @param input 稳定编码、显示名称、可空说明及 0–9999 的排序
     * @return 新增字典及其并发版本
     */
    Dictionary createDictionary(UUID actor, DictionaryManagement.CreateDictionary input);

    /**
     * 新建共享基础项或同字典子项，适用租户同时获得对应的独立引用标识。
     * @param actor 可信平台账号
     * @param dictionaryId 已启用的共享字典 UUID
     * @param input 同字典内唯一的编码及字符串业务值，以及名称、说明、排序
     * @return 新增基础项及其并发版本
     */
    Item createItem(UUID actor, UUID dictionaryId, DictionaryManagement.CreateItem input);

    /** @param access 统一功能授权 @param repository 平台存储端口 @param transaction 查询与写入事务端口 @return 已接入平台准入的查询用例 */
    static PlatformDictionaryManagement create(AccessAuthorization access, PlatformDictionaryRepository repository,
            TenantParameterTransaction transaction) {
        return new PlatformDictionaryService(access, repository, transaction);
    }
    /** @param enabled 目标状态，必填 @param version 当前记录的并发版本，必须为非负值 */
    record StatusCommand(Boolean enabled, Long version) {}

    /** 启停共享字典。停用仅影响共享基础项的选用，保留租户扩展及历史名称。 */
    void setDictionaryStatus(UUID actor, UUID dictionaryId, StatusCommand input);

    /** 启停指定字典中的基础项，保留稳定业务值及历史引用。 */
    void setItemStatus(UUID actor, UUID dictionaryId, UUID itemId, StatusCommand input);

    /** 状态变化历史；时间由数据库按 UTC 生成。 */
    record StatusHistory(DictionaryManagement.Status before, DictionaryManagement.Status after,
                         UUID actor, Instant at, long version) {}

    /** 状态历史页，页码从 1 开始。 */
    record StatusHistoryPage(List<StatusHistory> items, long total) {}

    /** @param itemId 可空，空表示共享字典自身历史 @param page 从 1 开始 @param size 1–100 条每页 */
    StatusHistoryPage statusHistory(UUID actor, UUID dictionaryId, UUID itemId, int page, int size);
}
