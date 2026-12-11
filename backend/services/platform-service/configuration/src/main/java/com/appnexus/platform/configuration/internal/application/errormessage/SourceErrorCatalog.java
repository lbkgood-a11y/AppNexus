package com.appnexus.platform.configuration.internal.application.errormessage;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** 从随应用发布的源码投影读取旧错误元数据，按公开码合并归属和响应变体。 */
final class SourceErrorCatalog {
    record Metadata(List<String> modules, List<String> categories, List<Integer> statuses,
                    List<String> parameters, boolean parametersKnown) {}

    private static final class Aggregate {
        private final TreeSet<String> modules = new TreeSet<>();
        private final TreeSet<String> categories = new TreeSet<>();
        private final TreeSet<Integer> statuses = new TreeSet<>();
        private final TreeSet<String> parameters = new TreeSet<>();
        private boolean parametersKnown;

        Metadata metadata() {
            return new Metadata(List.copyOf(modules), List.copyOf(categories), List.copyOf(statuses),
                List.copyOf(parameters), parametersKnown);
        }
    }

    private SourceErrorCatalog() {}

    /** @return 构建随附的只读目录；独立宿主缺少投影时保留运行时定义 */
    static Map<String, Metadata> load() {
        var source = SourceErrorCatalog.class.getResourceAsStream("/appnexus/error-catalog.tsv");
        if (source == null) return Map.of();
        var entries = new TreeMap<String, Aggregate>();
        try (var reader = new BufferedReader(new InputStreamReader(source, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isBlank() || line.startsWith("#")) continue;
                var row = line.split("\\t", -1);
                if (row.length != 5) throw new IllegalStateException("错误目录投影列数无效");
                var entry = entries.computeIfAbsent(row[1], ignored -> new Aggregate());
                entry.modules.add(row[0]);
                if (!row[2].isEmpty()) entry.statuses.add(Integer.parseInt(row[2]));
                if (!row[3].isEmpty()) entry.categories.add(row[3]);
                if (!"?".equals(row[4])) {
                    entry.parametersKnown = true;
                    if (!row[4].isEmpty()) entry.parameters.addAll(Arrays.asList(row[4].split(",")));
                }
            }
        } catch (IOException failure) {
            throw new IllegalStateException("无法读取错误目录投影", failure);
        }
        var result = new TreeMap<String, Metadata>();
        entries.forEach((code, entry) -> result.put(code, entry.metadata()));
        return Map.copyOf(result);
    }
}
