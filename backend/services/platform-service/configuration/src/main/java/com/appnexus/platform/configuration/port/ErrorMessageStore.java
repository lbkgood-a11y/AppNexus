package com.appnexus.platform.configuration.port;

import com.appnexus.platform.configuration.ErrorMessageManagement.Draft;
import com.appnexus.platform.configuration.ErrorMessageManagement.Revision;
import com.appnexus.platform.configuration.ErrorMessageManagement.Templates;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 双语错误文案存储端口；所有写入均参加调用者事务。 */
public interface ErrorMessageStore {
    /**
     * @param draft 已持久化草稿
     * @param publishedVersion 最新不可变发布版本；从未发布为空
     * @param contract 最新发布的参数契约；从未发布为空
     */
    record Summary(Draft draft, Long publishedVersion, String contract) {}

    /**
     * 一次读取列表需要的草稿和发布摘要，不加载历史正文。
     * @param actor 已通过平台查询权限的可信账号
     * @return 按公开错误码索引的摘要
     */
    Map<String, Summary> summaries(UUID actor);

    /** @return 已保存草稿；从未编辑时为空 */
    Draft draft(String code, UUID actor);

    /** 创建初始行并获取排他锁，后续版本校验及写入使用同一事务。 */
    Draft lock(String code, Templates defaults, UUID actor);

    /** 写入新版本草稿及可信修改账号。 */
    void save(String code, Draft draft, UUID actor);

    /** 同一事务保存不可变历史及当前发布版本。 */
    void publish(String code, Draft draft, String contract, UUID actor);

    /** @return 最近发布版本，由新到旧 */
    List<Revision> history(String code, String contract, UUID actor);

    /** @return 同契约指定历史版本，无匹配时为空 */
    Revision revision(String code, String contract, long version, UUID actor);

    /** @return 当前发布且与运行契约兼容的双语文案，否则为空 */
    Templates active(String code, String contract);
}
