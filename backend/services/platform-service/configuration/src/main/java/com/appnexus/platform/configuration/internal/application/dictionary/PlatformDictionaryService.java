package com.appnexus.platform.configuration.internal.application.dictionary;

import com.appnexus.error.AppException;
import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.configuration.DictionaryManagement.CreateDictionary;
import com.appnexus.platform.configuration.DictionaryManagement.CreateItem;
import com.appnexus.platform.configuration.DictionaryManagement.Status;
import com.appnexus.platform.configuration.DictionaryValueStandard;
import com.appnexus.platform.configuration.PlatformDictionaryManagement;
import com.appnexus.platform.configuration.port.PlatformDictionaryRepository;
import com.appnexus.platform.configuration.port.TenantParameterTransaction;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 平台字典用例，复核统一平台权限并在同一事务内更新继承名称。 */
public final class PlatformDictionaryService implements PlatformDictionaryManagement {
    private static final AppException.Definition DENIED =
        new AppException.Definition("PLATFORM_DENIED", AppException.Kind.ACCESS_DENIED, Map.of());

    private static final AppException.Definition INVALID =
        new AppException.Definition("INVALID_DICTIONARY_INPUT", AppException.Kind.INVALID_REQUEST, Map.of());
    private static final AppException.Definition CONFLICT =
        new AppException.Definition("DICTIONARY_VERSION_CONFLICT", AppException.Kind.CONFLICT, Map.of());

    private final TenantParameterTransaction transaction;
    private final AccessAuthorization access;
    private final PlatformDictionaryRepository repository;

    /** @param access 统一功能授权 @param repository 平台字典固定存储端口 @param transaction 写入事务 */
    public PlatformDictionaryService(AccessAuthorization access, PlatformDictionaryRepository repository,
            TenantParameterTransaction transaction) {
        this.transaction = transaction;
        this.access = access;
        this.repository = repository;
    }

    @Override public List<Dictionary> dictionaries(UUID actor) {
        require(actor, "platform.dictionary:read");
        return repository.dictionaries(actor);
    }

    @Override public List<Item> items(UUID actor, UUID dictionaryId) {
        require(actor, "platform.dictionary:read");
        return repository.items(actor, dictionaryId);
    }

    @Override public void renameItem(UUID actor, UUID dictionaryId, UUID itemId, RenameItem input) {
        require(actor, "platform.dictionary:read");
        require(actor, "platform.dictionary:item_update");
        if (input == null || input.name() == null || input.name().isBlank() || input.name().strip().length() > 100
                || input.version() == null || input.version() < 0) {
            throw AppException.of(INVALID, Map.of());
        }
        transaction.required(() -> {
            if (!repository.renameItem(actor, dictionaryId, itemId, input.name().strip(), input.version())) {
                throw AppException.of(CONFLICT, Map.of());
            }
            return null;
        });
    }

    @Override public Dictionary createDictionary(UUID actor, CreateDictionary input) {
        require(actor, "platform.dictionary:read");
        require(actor, "platform.dictionary:create");
        if (input == null || !DictionaryValueStandard.validCode(input.code())
                || !validMetadata(input.name(), input.description(), input.sortOrder())) {
            throw AppException.of(INVALID, Map.of());
        }
        var normalized = new CreateDictionary(input.code(), input.name().strip(), input.description(), input.sortOrder());
        return transaction.required(() -> repository.createDictionary(actor, UUID.randomUUID(), normalized));
    }

    @Override public Item createItem(UUID actor, UUID dictionaryId, CreateItem input) {
        require(actor, "platform.dictionary:read");
        require(actor, "platform.dictionary:item_create");
        if (input == null || !DictionaryValueStandard.validCode(input.code())
                || !DictionaryValueStandard.validValue(input.value())
                || !validMetadata(input.name(), input.description(), input.sortOrder())) {
            throw AppException.of(INVALID, Map.of());
        }
        var normalized = new CreateItem(input.parentId(), input.code(), input.value(), input.name().strip(),
            input.description(), input.sortOrder());
        return transaction.required(() -> {
            Item item = repository.createItem(actor, dictionaryId, UUID.randomUUID(), normalized);
            if (item == null) {
                throw AppException.of(CONFLICT, Map.of());
            }
            return item;
        });
    }

    @Override public void setDictionaryStatus(UUID actor, UUID dictionaryId, StatusCommand input) {
        setStatus(actor, dictionaryId, null, input);
    }

    @Override public void setItemStatus(UUID actor, UUID dictionaryId, UUID itemId, StatusCommand input) {
        setStatus(actor, dictionaryId, itemId, input);
    }

    private void setStatus(UUID actor, UUID dictionaryId, UUID itemId, StatusCommand input) {
        require(actor, "platform.dictionary:read");
        require(actor, "platform.dictionary:set_status");
        if (input == null || input.enabled() == null || input.version() == null || input.version() < 0) {
            throw AppException.of(INVALID, Map.of());
        }
        transaction.required(() -> {
            Status status = input.enabled() ? Status.ENABLED : Status.DISABLED;
            if (!repository.setStatus(actor, dictionaryId, itemId, status, input.version())) {
                throw AppException.of(CONFLICT, Map.of());
            }
            return null;
        });
    }

    @Override public StatusHistoryPage statusHistory(UUID actor, UUID dictionaryId, UUID itemId, int page, int size) {
        require(actor, "platform.dictionary:read");
        if (page < 1 || size < 1 || size > 100) {
            throw AppException.of(INVALID, Map.of());
        }
        return transaction.required(() -> repository.statusHistory(actor, dictionaryId, itemId, (page-1L)*size, size));
    }

    private static boolean validMetadata(String name, String description, int sortOrder) {
        return name != null && !name.isBlank() && name.strip().length() <= 100
            && (description == null || description.length() <= 500) && sortOrder >= 0 && sortOrder <= 9999;
    }

    private void require(UUID actor, String permission) {
        if (actor == null || !access.hasPermission(AccessAuthorization.Subject.platform(actor), permission)) {
            throw AppException.of(DENIED, Map.of());
        }
    }
}
