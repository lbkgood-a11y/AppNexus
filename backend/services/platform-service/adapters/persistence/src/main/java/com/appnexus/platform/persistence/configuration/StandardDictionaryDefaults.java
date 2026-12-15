package com.appnexus.platform.persistence.configuration;

import com.appnexus.platform.configuration.DictionaryValueStandard;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 解析版本化的标准字典资源。已发布资源及其历史迁移语义保持固定。 */
public final class StandardDictionaryDefaults {
    private StandardDictionaryDefaults() {}

    /**
     * 预置及迁移映射；业务读取不支持旧值别名。
     * @param dictionaryCode 目标字典语义编码，租户内唯一
     * @param dictionaryName 新租户默认中文名称，不覆盖租户已维护名称
     * @param oldValue 仅供一次性离线迁移匹配的旧稳定值
     * @param code 新字典项小写语义编码，同字典内唯一
     * @param value 新稳定业务值，标准码或大写语义码
     * @param name 新租户默认显示名称，不覆盖现有项名称
     */
    public record Entry(String dictionaryCode, String dictionaryName, String oldValue,
                        String code, String value, String name) {}

    /** @return V102 不可变 UTF-8 资源；修改清单必须新增版本，不能改变已部署迁移校验和 */
    public static byte[] resource() {
        return readResource("/dictionary-value-standard-v102.tsv");
    }

    /** @return V262 不可变 UTF-8 供应链协议字典资源，用于既有和新租户预置 */
    public static byte[] supplyAgreementResource() {
        return readResource("/dictionary-supply-agreement-v262.tsv");
    }

    private static byte[] readResource(String path) {
        try (var input = StandardDictionaryDefaults.class.getResourceAsStream(path)) {
            return Objects.requireNonNull(input).readAllBytes();
        } catch (java.io.IOException error) {
            throw new IllegalStateException("DICTIONARY_STANDARD_UNAVAILABLE", error);
        }
    }

    /** @return 已校验且无重复的预置项；禁止将资源错误静默转换为部分初始化 */
    public static List<Entry> entries() {
        return parse(resource());
    }

    /** @return V262 单独声明的协议字典项，旧业务值为空，不执行存量值重写 */
    public static List<Entry> supplyAgreementEntries() {
        return parse(supplyAgreementResource());
    }

    private static List<Entry> parse(byte[] source) {
        var result = new ArrayList<Entry>();
        var codes = new HashSet<String>();
        var values = new HashSet<String>();
        for (String line : new String(source, StandardCharsets.UTF_8).split("\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            var fields = line.stripTrailing().split("\t", -1);
            if (fields.length != 6) throw new IllegalStateException("INVALID_DICTIONARY_STANDARD");
            var entry = new Entry(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5]);
            if (!DictionaryValueStandard.validCode(entry.dictionaryCode()) || !DictionaryValueStandard.validCode(entry.code())
                || !DictionaryValueStandard.validValue(entry.value())
                || !codes.add(entry.dictionaryCode() + ":" + entry.code())
                || !values.add(entry.dictionaryCode() + ":" + entry.value()))
                throw new IllegalStateException("INVALID_DICTIONARY_STANDARD");
            result.add(entry);
        }
        return List.copyOf(result);
    }

}
