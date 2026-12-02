package com.appnexus.platform.configuration.port;

import com.appnexus.platform.configuration.DictionaryManagement.CreateDictionary;
import com.appnexus.platform.configuration.DictionaryManagement.CreateItem;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.Dictionary;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.Item;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.StatusHistoryPage;
import com.appnexus.platform.configuration.DictionaryManagement.Status;
import java.util.List;
import java.util.UUID;

/** 配置上下文的共享字典存储端口，读取平台记录，不接受租户上下文。 */
public interface PlatformDictionaryRepository {
    /** @return 共享字典目录 */
    List<Dictionary> dictionaries(UUID actor);

    /** @param dictionaryId 平台字典标识 @return 同一字典的基础项 */
    List<Item> items(UUID actor, UUID dictionaryId);
    /** 更新指定版本的基础项及继承该名称的关联项；调用方持有写事务。 */
    boolean renameItem(UUID actor, UUID dictionaryId, UUID itemId, String name, long version);
    /** 创建字典和租户容器，调用方持有授权写事务。 */
    Dictionary createDictionary(UUID actor, UUID id, CreateDictionary input);

    /** 尝试创建基础项和投影；父字典不可用时返回空。 */
    Item createItem(UUID actor, UUID dictionaryId, UUID id, CreateItem input);
    /** 更新状态及租户投影并追加历史；itemId 为空时更新字典。版本不符返回 false。 */
    boolean setStatus(UUID actor, UUID dictionaryId, UUID itemId, Status status, long version);

    /** 获取指定字典或基础项的状态历史，只读平台记录。 */
    StatusHistoryPage statusHistory(UUID actor, UUID dictionaryId, UUID itemId, long offset, int size);
}
