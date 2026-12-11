package com.appnexus.platform.configuration;

import com.appnexus.error.AppException;
import com.appnexus.platform.authorization.AccessAuthorization;
import com.appnexus.platform.configuration.internal.application.errormessage.ErrorMessageService;
import com.appnexus.platform.configuration.port.ErrorMessageStore;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 平台公开错误文案管理用例，语义及参数定义随应用版本发布。 */
public interface ErrorMessageManagement {
    /** HTTP 字段约束与文案用例共用同一拒绝码。 */
    AppException.Definition INVALID = new AppException.Definition("ERROR_MESSAGE_INVALID",AppException.Kind.INVALID_REQUEST,Map.of());
    AppException.Definition DISPLAY_NAME = new AppException.Definition(
        "INVALID_DISPLAY_NAME", AppException.Kind.INVALID_REQUEST, Map.of("maxLength", Integer.class));
    AppException.Definition ORGANIZATION_CHANGED = new AppException.Definition(
        "ORGANIZATION_CHANGED", AppException.Kind.CONFLICT, Map.of());

    /** @param zh 简体中文纯文本模板 @param en 英文纯文本模板 */
    record Templates(String zh, String en) {}
    /** @param version 草稿并发版本，初始为 0 @param templates 待保存的两种语言 */
    record Draft(long version, Templates templates) {}
    /** @param version 当前草稿版本 @param revision 待恢复的历史发布版本 */
    record Rollback(long version, long revision) {}
    /** @param version 发布时的版本 @param templates 双语已发布模板 @param actor 可信发布账号 @param at UTC 发布时间 */
    record Revision(long version, Templates templates, UUID actor, Instant at) {}
    /** @param code 已登记公开码 @param parameters 允许占位符 @param draft 当前草稿 @param history 最近发布历史 */
    record Entry(String code, String owner, String category, int status, List<String> parameters,
        Draft draft, Long publishedVersion, List<Revision> history, List<String> modules,
        List<String> categories, List<Integer> statuses, boolean parametersKnown) {}

    /** @return 平台有权读取的错误目录及待发布文案 */
    List<Entry> list(UUID actor);

    /**
     * 查询目录摘要，或者只展开指定错误的历史版本。
     * @param actor 可信且具备平台查询权限的账号
     * @param code 要查询的公开错误码；为空时返回全部目录
     * @param summary 只返回摘要，不携带历史正文
     * @return 平台管理结果，仍由同一操作准入
     */
    List<Entry> list(UUID actor, String code, boolean summary);

    /** @return 保存后的草稿与版本 */
    Draft save(UUID actor, String code, Draft draft);

    /** @return 使用受控参数的双语纯文本预览 */
    Templates preview(UUID actor, String code, Templates templates);

    /** 发布同一草稿版本的两种语言。 */
    void publish(UUID actor, String code, long version);

    /** 用指定历史作为新的发布版本，保留原历史。 */
    void rollback(UUID actor, String code, Rollback rollback);

    /** @return 与当前契约兼容的发布文案，缺省为空供客户端继续使用内置翻译 */
    Templates published(String code, int status);

    /** @return 使用统一权限及事务端口的公开实现 */
    static ErrorMessageManagement create(AccessAuthorization access, ErrorMessageStore store,
            com.appnexus.platform.configuration.port.TenantParameterTransaction transaction) {
        return new ErrorMessageService(access, store, transaction);
    }
}
