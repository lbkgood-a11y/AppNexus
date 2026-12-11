package com.appnexus.platform.persistence.configuration;

import com.appnexus.platform.configuration.ErrorMessageManagement.*;
import com.appnexus.platform.configuration.port.ErrorMessageStore;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** 持久化平台草稿并原子追加双语发布历史。 */
@Repository
public class MyBatisErrorMessageStore implements ErrorMessageStore, com.appnexus.platform.authorization.DataAccessDeclaration.Executor {
    private final ErrorMessageMapper mapper;
    private final PublishedErrorMessageMapper published;

    /** @param mapper 固定平台存储映射 */
    public MyBatisErrorMessageStore(ErrorMessageMapper mapper, PublishedErrorMessageMapper published) { this.mapper = mapper; this.published = published; }

    /** @return 实际由固定平台 Mapper 门禁约束的文案资源 */
    @Override public java.util.Set<String> enforcedResources() {
        return java.util.Set.of("platform.errormessage");
    }

    @Override public Map<String, Summary> summaries(UUID actor) {
        return mapper.summaries(actor.toString()).stream().collect(Collectors.toUnmodifiableMap(
            ErrorMessageMapper.SummaryRow::code,
            row -> new Summary(new Draft(row.version(), new Templates(row.textZh(), row.textEn())),
                row.publishedVersion(), row.contract())));
    }

    @Override public Draft draft(String code, UUID actor) { return draft(mapper.draft(code,actor.toString())); }

    @Override public Draft lock(String code, Templates defaults, UUID actor) {
        mapper.ensure(UUID.randomUUID().toString(),code,defaults.zh(),defaults.en(),actor.toString());
        return draft(mapper.lock(code,actor.toString()));
    }

    @Override public void save(String code, Draft draft, UUID actor) {
        mapper.save(code,draft.templates().zh(),draft.templates().en(),draft.version(),actor.toString());
    }

    @Override public void publish(String code, Draft draft, String contract, UUID actor) {
        mapper.append(UUID.randomUUID().toString(),code,draft.version(),contract,draft.templates().zh(),
            draft.templates().en(),actor.toString());
        save(code,draft,actor);
    }

    @Override public List<Revision> history(String code, String contract, UUID actor) {
        return mapper.history(code,contract,actor.toString()).stream().map(MyBatisErrorMessageStore::revision).toList();
    }

    @Override public Revision revision(String code, String contract, long version, UUID actor) {
        return revision(mapper.revision(code,contract,version,actor.toString()));
    }

    private static Draft draft(ErrorMessageMapper.DraftRow row) {
        return row == null ? null : new Draft(row.version(),new Templates(row.textZh(),row.textEn()));
    }

    private static Revision revision(ErrorMessageMapper.RevisionRow row) {
        return row == null ? null : new Revision(row.version(),new Templates(row.textZh(),row.textEn()),
            UUID.fromString(row.actor()),row.at());
    }

    @Override public Templates active(String code, String contract) {
        return published.active(code,contract);
    }
}
