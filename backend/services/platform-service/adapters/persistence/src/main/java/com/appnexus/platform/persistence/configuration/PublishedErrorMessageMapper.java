package com.appnexus.platform.persistence.configuration;

import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.persistence.mybatis.PlatformScoped;
import com.appnexus.platform.configuration.ErrorMessageManagement.Templates;
import org.apache.ibatis.annotations.*;

/** 面向错误响应的只读、固定发布投影，不读取未发布草稿。 */
@Mapper
@PlatformScoped(tables={"platform_error_message_revision"})
public interface PublishedErrorMessageMapper {
    /** @return 兼容契约下的当前已发布文案；最长 1 秒，故障降级至内置翻译 */
    @GuardedScope(publishedErrorMessageRead=true)
    @Options(timeout=1)
    @Select("""
        SELECT current_revision.text_zh zh,current_revision.text_en en
        FROM (
            SELECT contract,text_zh,text_en FROM platform_error_message_revision
            WHERE error_code=#{code} ORDER BY version DESC LIMIT 1
        ) current_revision WHERE current_revision.contract=#{contract}
        """)
    Templates active(@Param("code") String code,@Param("contract") String contract);
}
