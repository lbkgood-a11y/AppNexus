package db.migration;

import com.appnexus.persistence.migration.MigrationSession;
import com.appnexus.platform.persistence.configuration.DictionaryProvisioningMapper;
import com.appnexus.platform.persistence.configuration.HistoricalDictionaryMapper;
import com.appnexus.platform.persistence.configuration.MyBatisDictionaryProvisioning;
import com.appnexus.platform.persistence.configuration.StandardDictionaryDefaults;
import java.util.UUID;
import java.util.zip.CRC32;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** 为存量租户预置协议字典，仅补缺失项，保留已经维护的业务值、名称、状态和审计。 */
public final class V262__supply_agreement_dictionaries extends BaseJavaMigration {
    /** @return 固定预置资源的 CRC，资源变更必须使用新迁移版本 */
    @Override
    public Integer getChecksum() {
        var crc = new CRC32();
        crc.update(StandardDictionaryDefaults.supplyAgreementResource());
        return (int) crc.getValue();
    }

    /**
     * 在 Flyway 连接上原子补齐所有既有租户的字典，数据库写入系统审计时间，账号为空。
     * @param context Flyway 迁移上下文，连接仍由 Flyway 负责释放
     * @throws Exception 查询、写入或事务发生故障时停止迁移
     */
    @Override
    public void migrate(Context context) throws Exception {
        var entries = StandardDictionaryDefaults.supplyAgreementEntries();
        int offset = StandardDictionaryDefaults.entries().size();
        var connection = context.getConnection();
        boolean ownTransaction = connection.getAutoCommit();
        if (ownTransaction) {
            connection.setAutoCommit(false);
        }
        try {
            try (var session = new MigrationSession(connection, HistoricalDictionaryMapper.class,
                    DictionaryProvisioningMapper.class)) {
                var mapper = session.mapper(DictionaryProvisioningMapper.class);
                for (String tenant : session.mapper(HistoricalDictionaryMapper.class).tenants()) {
                    MyBatisDictionaryProvisioning.seedEntries(mapper, UUID.fromString(tenant), null, offset, entries);
                }
            }
            if (ownTransaction) {
                connection.commit();
            }
        } catch (Exception failure) {
            if (ownTransaction) {
                connection.rollback();
            }
            throw failure;
        } finally {
            if (ownTransaction) {
                connection.setAutoCommit(true);
            }
        }
    }
}
