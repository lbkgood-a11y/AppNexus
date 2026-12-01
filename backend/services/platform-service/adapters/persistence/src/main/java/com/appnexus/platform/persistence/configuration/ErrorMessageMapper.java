package com.appnexus.platform.persistence.configuration;

import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.persistence.mybatis.GuardedScope;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 平台错误文案的固定 MyBatis 语句。 */
@Mapper
@PlatformScoped(tables={"platform_error_message","platform_error_message_revision"})
public interface ErrorMessageMapper {
    /** @param version 并发版本 @param textZh 中文 @param textEn 英文 */
    record DraftRow(long version, String textZh, String textEn) {}
    /** 发布历史包含可信操作者与 UTC 时间。 */
    record RevisionRow(long version, String textZh, String textEn, String actor, Instant at) {}

    /** 批量列表行，保留最新发布的契约以便应用层检查当前版本兼容性。 */
    record SummaryRow(String code, long version, String textZh, String textEn,
                      Long publishedVersion, String contract) {}

    /**
     * 用错误码和版本唯一键定位最新发布；不加载其文案或历史版本。
     * @param actor 可信平台查询账号
     * @return 与草稿数量相同的摘要行
     */
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read")
    @Select("""
        SELECT d.error_code code,d.version,d.text_zh textZh,d.text_en textEn,
               r.version publishedVersion,r.contract
        FROM platform_error_message d
        LEFT JOIN platform_error_message_revision r
          ON r.error_code=d.error_code AND r.version=(
            SELECT MAX(latest.version) FROM platform_error_message_revision latest
            WHERE latest.error_code=d.error_code
          )
        WHERE #{actor} IS NOT NULL
        """)
    List<SummaryRow> summaries(@Param("actor") String actor);

    /** @return 草稿，不存在时为空 */
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read")
    @Select("SELECT version,text_zh textZh,text_en textEn FROM platform_error_message WHERE error_code=#{code} AND #{actor} IS NOT NULL")
    DraftRow draft(@Param("code") String code,@Param("actor") String actor);

    /** 无草稿时原子建行；已存在时仅保留原行及审计。 */
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read",platformInsert=true,platformWritePermissions={"platform.errormessage:save","platform.errormessage:publish","platform.errormessage:rollback"})
    @Insert("""
        INSERT INTO platform_error_message(id,error_code,text_zh,text_en,version,created_by,updated_by)
        VALUES(UUID_TO_BIN(#{id}),#{code},#{zh},#{en},0,UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
        ON DUPLICATE KEY UPDATE id=id
        """)
    void ensure(@Param("id") String id,@Param("code") String code,@Param("zh") String zh,
        @Param("en") String en,@Param("actor") String actor);

    /** @return 当前事务持有的草稿锁 */
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read")
    @Select("SELECT version,text_zh textZh,text_en textEn FROM platform_error_message WHERE error_code=#{code} AND #{actor} IS NOT NULL FOR UPDATE")
    DraftRow lock(@Param("code") String code,@Param("actor") String actor);

    /** 更新已经锁定的草稿与数据库生成的 UTC 审计时间。 */
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read",platformUpdate=true,platformWritePermissions={"platform.errormessage:save","platform.errormessage:publish","platform.errormessage:rollback"})
    @Update("""
        UPDATE platform_error_message SET text_zh=#{zh},text_en=#{en},version=#{version},
            updated_by=UUID_TO_BIN(#{actor}),updated_at=CURRENT_TIMESTAMP(6) WHERE error_code=#{code}
        """)
    void save(@Param("code") String code,@Param("zh") String zh,@Param("en") String en,
        @Param("version") long version,@Param("actor") String actor);

    /** 发布不可变的同版本双语历史。 */
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read",platformInsert=true,platformWritePermissions={"platform.errormessage:publish","platform.errormessage:rollback"})
    @Insert("""
        INSERT INTO platform_error_message_revision(id,error_code,version,contract,text_zh,text_en,created_by,updated_by)
        VALUES(UUID_TO_BIN(#{id}),#{code},#{version},#{contract},#{zh},#{en},UUID_TO_BIN(#{actor}),UUID_TO_BIN(#{actor}))
        """)
    void append(@Param("id") String id,@Param("code") String code,@Param("version") long version,
        @Param("contract") String contract,@Param("zh") String zh,@Param("en") String en,@Param("actor") String actor);

    /** @return 契约兼容的最近 30 次发布与回滚；查询超时 1 秒，错误响应可降级 */
    @Options(timeout=1)
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read")
    @Select("""
        SELECT version,text_zh textZh,text_en textEn,BIN_TO_UUID(created_by) actor,created_at at
        FROM platform_error_message_revision WHERE error_code=#{code} AND contract=#{contract} AND #{actor} IS NOT NULL
        ORDER BY version DESC LIMIT 30
        """)
    List<RevisionRow> history(@Param("code") String code,@Param("contract") String contract,@Param("actor") String actor);

    /** @return 同错误码同契约的指定版本，仅供已授权回滚使用 */
    @GuardedScope(platformActor="actor",platformPermission="platform.errormessage:read")
    @Select("""
        SELECT version,text_zh textZh,text_en textEn,BIN_TO_UUID(created_by) actor,created_at at
        FROM platform_error_message_revision WHERE error_code=#{code} AND contract=#{contract} AND #{actor} IS NOT NULL AND version=#{version}
        """)
    RevisionRow revision(@Param("code") String code,@Param("contract") String contract,@Param("version") long version,@Param("actor") String actor);

}
