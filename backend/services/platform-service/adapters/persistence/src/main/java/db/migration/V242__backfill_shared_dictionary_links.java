package db.migration;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.zip.CRC32;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** 回填现存租户的共享字典关联，原记录和业务引用继续使用原主键。 */
public final class V242__backfill_shared_dictionary_links extends BaseJavaMigration {
    private static final String CONFLICTS = """
        SELECT 1 FROM tenant_dictionary d
        JOIN platform_dictionary p ON p.code=d.code
        JOIN tenant_dictionary_item i ON i.dictionary_id=d.id AND i.tenant_id=d.tenant_id
        JOIN platform_dictionary_item pi ON pi.dictionary_id=p.id
          AND (pi.code=i.code OR pi.item_value=i.item_value)
        WHERE pi.code<>i.code OR CAST(pi.item_value AS BINARY)<>CAST(i.item_value AS BINARY)
        LIMIT 1
        """;
    private static final List<String> BACKFILL = List.of(
        """
        INSERT INTO tenant_dictionary(id,tenant_id,code,name,description,status,sort_order,created_by,updated_by)
        SELECT UUID_TO_BIN(UUID()),t.id,p.code,p.name,p.description,'ENABLED',p.sort_order,NULL,NULL
        FROM platform_tenant t CROSS JOIN platform_dictionary p
        WHERE NOT EXISTS(SELECT 1 FROM tenant_dictionary d WHERE d.tenant_id=t.id AND d.code=p.code)
        """,
        """
        UPDATE tenant_dictionary_item i
        JOIN tenant_dictionary d ON d.id=i.dictionary_id AND d.tenant_id=i.tenant_id
        JOIN platform_dictionary p ON p.code=d.code
        JOIN platform_dictionary_item pi ON pi.dictionary_id=p.id
          AND pi.code=i.code AND CAST(pi.item_value AS BINARY)=CAST(i.item_value AS BINARY)
        SET i.platform_item_id=pi.id,
            i.platform_name_override=IF(i.deleted_at IS NULL AND d.deleted_at IS NULL
                AND CAST(i.name AS BINARY)<>CAST(pi.name AS BINARY),i.name,NULL),
            i.version=i.version+1,i.updated_by=NULL,i.updated_at=CURRENT_TIMESTAMP(6)
        WHERE i.platform_item_id IS NULL
        """,
        """
        INSERT INTO tenant_dictionary_item(id,tenant_id,dictionary_id,platform_item_id,code,item_value,
          name,description,status,sort_order,created_by,updated_by)
        SELECT UUID_TO_BIN(UUID()),d.tenant_id,d.id,pi.id,pi.code,pi.item_value,pi.name,pi.description,
          IF(p.status='ENABLED',pi.status,'DISABLED'),pi.sort_order,NULL,NULL
        FROM tenant_dictionary d
        JOIN platform_dictionary p ON p.code=d.code
        JOIN platform_dictionary_item pi ON pi.dictionary_id=p.id AND pi.parent_id IS NULL
        WHERE d.deleted_at IS NULL AND NOT EXISTS(SELECT 1 FROM tenant_dictionary_item i
          WHERE i.tenant_id=d.tenant_id AND i.dictionary_id=d.id AND i.platform_item_id=pi.id)
        """
    );

    /** @return 固定迁移语句的校验和 */
    @Override public Integer getChecksum() {
        var crc = new CRC32();
        crc.update(CONFLICTS.getBytes(StandardCharsets.UTF_8));
        for (String sql : BACKFILL) crc.update(sql.getBytes(StandardCharsets.UTF_8));
        return (int) crc.getValue();
    }

    /**
     * 以单一事务执行预检和回填。软删除占用仍保留，历史名称差异转为租户覆盖。
     * @param context Flyway 的专用连接
     * @throws SQLException 存在歧义或写入失败时回滚
     */
    @Override public void migrate(Context context) throws SQLException {
        var connection = context.getConnection();
        boolean managesTransaction = connection.getAutoCommit();
        if (managesTransaction) connection.setAutoCommit(false);
        try (var statement = connection.createStatement()) {
            try (var conflicts = statement.executeQuery(CONFLICTS)) {
                if (conflicts.next()) throw new SQLException("PLATFORM_DICTIONARY_ITEM_CONFLICT");
            }
            for (String sql : BACKFILL) statement.executeUpdate(sql);
            if (managesTransaction) connection.commit();
        } catch (SQLException failure) {
            if (managesTransaction) connection.rollback();
            throw failure;
        } finally {
            if (managesTransaction) connection.setAutoCommit(true);
        }
    }
}
