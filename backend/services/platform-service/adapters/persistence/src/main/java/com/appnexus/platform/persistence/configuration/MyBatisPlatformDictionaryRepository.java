package com.appnexus.platform.persistence.configuration;

import com.appnexus.error.AppException;
import com.appnexus.platform.authorization.DataAccessDeclaration;
import com.appnexus.platform.configuration.DictionaryManagement.CreateDictionary;
import com.appnexus.platform.configuration.DictionaryManagement.CreateItem;
import com.appnexus.platform.configuration.DictionaryManagement.Status;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.Dictionary;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.Item;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.StatusHistory;
import com.appnexus.platform.configuration.PlatformDictionaryManagement.StatusHistoryPage;
import com.appnexus.platform.configuration.port.PlatformDictionaryRepository;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

/** 映射固定共享字典记录，使用平台范围，不回传租户数据。 */
@Repository
public class MyBatisPlatformDictionaryRepository implements PlatformDictionaryRepository, DataAccessDeclaration.Executor {
    private static final AppException.Definition COLLISION =
        new AppException.Definition("DICTIONARY_CODE_CONFLICT", AppException.Kind.CONFLICT, Map.of());
    private final PlatformDictionaryMapper mapper;

    /** @param mapper 固定平台字典映射 */
    public MyBatisPlatformDictionaryRepository(PlatformDictionaryMapper mapper) {
        this.mapper = mapper;
    }

    /** @return 固定平台查询所覆盖的资源 */
    @Override public Set<String> enforcedResources() {
        return Set.of("platform.dictionary", "platform.dictionary.item");
    }

    @Override public List<Dictionary> dictionaries(UUID actor) {
        return mapper.dictionaries(actor.toString()).stream().map(row -> new Dictionary(UUID.fromString(row.id()),
            row.code(), row.name(), row.description(), Status.valueOf(row.status()), row.sortOrder(),
            row.version(), row.updatedAt())).toList();
    }

    @Override public List<Item> items(UUID actor, UUID dictionaryId) {
        return mapper.items(actor.toString(), dictionaryId.toString()).stream().map(row -> new Item(UUID.fromString(row.id()),
            dictionaryId, row.parentId() == null ? null : UUID.fromString(row.parentId()), row.code(),
            row.value(), row.name(), row.description(), Status.valueOf(row.status()), row.sortOrder(),
            row.version(), row.updatedAt())).toList();
    }
    @Override public boolean renameItem(UUID actor, UUID dictionaryId, UUID itemId, String name, long version) {
        String account = actor.toString();
        String item = itemId.toString();
        if (mapper.renameItem(account, dictionaryId.toString(), item, name, version) != 1) {
            return false;
        }
        mapper.renameInheritedItems(account, item, name);
        return true;
    }
    @Override public Dictionary createDictionary(UUID actor, UUID id, CreateDictionary input) {
        mapper.lockSharedCatalog(actor.toString());
        try {
            mapper.createDictionary(actor.toString(), id.toString(), input.code(), input.name(),
                input.description(), input.sortOrder());
            mapper.projectDictionary(actor.toString(), id.toString());
        } catch (DuplicateKeyException conflict) {
            throw AppException.of(COLLISION, Map.of());
        }
        return dictionaries(actor).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
    }

    @Override public Item createItem(UUID actor, UUID dictionaryId, UUID id, CreateItem input) {
        mapper.lockSharedCatalog(actor.toString());
        try {
            String parent = input.parentId() == null ? null : input.parentId().toString();
            if (mapper.createItem(actor.toString(), dictionaryId.toString(), id.toString(), parent, input.code(),
                    input.value(), input.name(), input.description(), input.sortOrder()) != 1) {
                return null;
            }
            mapper.ensureTenantContainers(actor.toString(), dictionaryId.toString());
            mapper.projectItem(actor.toString(), id.toString());
        } catch (DuplicateKeyException conflict) {
            throw AppException.of(COLLISION, Map.of());
        }
        return items(actor, dictionaryId).stream().filter(row -> row.id().equals(id)).findFirst().orElseThrow();
    }
    @Override public boolean setStatus(UUID actor, UUID dictionaryId, UUID itemId, Status status, long version) {
        String account = actor.toString(), dictionary = dictionaryId.toString();
        String item = itemId == null ? null : itemId.toString();
        mapper.lockSharedCatalog(account);
        mapper.lockTenantDictionaries(account, dictionary);
        int changed = itemId == null
            ? mapper.setDictionaryStatus(account, dictionary, status.name(), version)
            : mapper.setItemStatus(account, dictionary, item, status.name(), version);
        if (changed != 1) {
            return false;
        }
        mapper.projectStatus(account, dictionary, item);
        Status before = status == Status.ENABLED ? Status.DISABLED : Status.ENABLED;
        mapper.appendStatus(account, dictionary, item, before.name(), status.name(), version + 1);
        return true;
    }

    @Override public StatusHistoryPage statusHistory(UUID actor, UUID dictionaryId, UUID itemId, long offset, int size) {
        String account = actor.toString(), dictionary = dictionaryId.toString();
        String item = itemId == null ? null : itemId.toString();
        var rows = mapper.history(account, dictionary, item, offset, size).stream()
            .map(row -> new StatusHistory(Status.valueOf(row.before()), Status.valueOf(row.after()),
                UUID.fromString(row.actor()), row.at(), row.version())).toList();
        return new StatusHistoryPage(rows, mapper.historyCount(account, dictionary, item));
    }
}
