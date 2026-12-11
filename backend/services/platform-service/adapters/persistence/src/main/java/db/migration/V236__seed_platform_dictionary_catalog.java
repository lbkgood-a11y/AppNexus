package db.migration;

import com.appnexus.platform.persistence.configuration.StandardDictionaryDefaults;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.UUID;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** 从不可变 V102 清单初始化平台目录；租户记录保留原标识及审计。 */
public final class V236__seed_platform_dictionary_catalog extends BaseJavaMigration {
    /** @return 平台预置清单的校验和 */
    @Override
    public Integer getChecksum() {
        var checksum = new java.util.zip.CRC32();
        checksum.update(StandardDictionaryDefaults.resource());
        return (int) checksum.getValue();
    }

    /**
     * 在同一事务写入字典及字典项，任何失败都回滚预置数据。
     * @param context Flyway 提供的数据库连接
     * @throws Exception 无法写入完整平台目录时阻断迁移
     */
    @Override
    public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        boolean managesTransaction = connection.getAutoCommit();
        if (managesTransaction) connection.setAutoCommit(false);
        try (
            var dictionary = connection.prepareStatement("""
                INSERT INTO platform_dictionary(id,code,name,sort_order)
                VALUES(UUID_TO_BIN(?),?,?,?)
                """);
            var item = connection.prepareStatement("""
                INSERT INTO platform_dictionary_item(id,dictionary_id,code,item_value,name,sort_order)
                VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,?,?,?)
                """)
        ) {
            var initialized = new HashSet<String>();
            int order = 0;
            for (var entry : StandardDictionaryDefaults.entries()) {
                order++;
                String dictionaryId = stableId("platform-dictionary:" + entry.dictionaryCode());
                if (initialized.add(entry.dictionaryCode())) {
                    dictionary.setString(1, dictionaryId);
                    dictionary.setString(2, entry.dictionaryCode());
                    dictionary.setString(3, entry.dictionaryName());
                    dictionary.setInt(4, order);
                    dictionary.executeUpdate();
                }
                item.setString(1, stableId("platform-dictionary-item:" + entry.dictionaryCode() + ":" + entry.value()));
                item.setString(2, dictionaryId);
                item.setString(3, entry.code());
                item.setString(4, entry.value());
                item.setString(5, entry.name());
                item.setInt(6, order);
                item.executeUpdate();
            }
            linkExistingItems(connection);
            if (managesTransaction) connection.commit();
        } catch (Exception failure) {
            if (managesTransaction) connection.rollback();
            throw failure;
        } finally {
            if (managesTransaction) connection.setAutoCommit(true);
        }
    }

    /**
     * 只关联同字典中编码和值均匹配的既有项，保留历史行和引用。
     * @param connection 同一迁移事务的数据库连接
     * @throws java.sql.SQLException 编码和值冲突或关联失败时回滚整个预置事务
     */
    private static void linkExistingItems(java.sql.Connection connection) throws java.sql.SQLException {
        try (var statement = connection.createStatement();
             var conflicts = statement.executeQuery("""
                 SELECT 1
                 FROM tenant_dictionary d
                 JOIN platform_dictionary p ON p.code=d.code
                 JOIN tenant_dictionary_item i ON i.dictionary_id=d.id AND i.tenant_id=d.tenant_id
                 JOIN platform_dictionary_item pi ON pi.dictionary_id=p.id
                   AND (pi.code=i.code OR pi.item_value=i.item_value)
                 WHERE pi.code<>i.code OR BINARY pi.item_value<>BINARY i.item_value
                 LIMIT 1
                 """)) {
            if (conflicts.next()) throw new java.sql.SQLException("PLATFORM_DICTIONARY_ITEM_CONFLICT");
        }
        try (var statement = connection.createStatement()) {
            statement.executeUpdate("""
                UPDATE tenant_dictionary d
                JOIN platform_dictionary p ON p.code=d.code
                JOIN tenant_dictionary_item i ON i.dictionary_id=d.id AND i.tenant_id=d.tenant_id
                JOIN platform_dictionary_item pi ON pi.dictionary_id=p.id
                  AND pi.code=i.code AND pi.item_value=i.item_value
                SET i.platform_item_id=pi.id,
                    i.platform_name_override=IF(i.deleted_at IS NULL AND d.deleted_at IS NULL
                        AND BINARY i.name<>BINARY pi.name,i.name,NULL),
                    i.updated_at=i.updated_at
                """);
        }
    }

    private static String stableId(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
