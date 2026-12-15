package com.appnexus.contracts.businessobject;

import java.util.Map;
import java.util.Set;

/**
 * 业务对象的字段元数据与操作读写上限，由对象原 Provider 持有。
 * @param fields 稳定字段路径到字段声明的映射，明细使用限定路径
 * @param operations 对象内操作编码到字段集合的映射
 */
public record ObjectFieldModel(Map<String, Field> fields, Map<String, Access> operations) {
    /** 固化声明并阻止操作引用未登记字段。 */
    public ObjectFieldModel {
        fields = Map.copyOf(fields);
        operations = Map.copyOf(operations);
        for (Access access : operations.values()) {
            if (!fields.keySet().containsAll(access.readable()) || !fields.keySet().containsAll(access.writable())) {
                throw new IllegalArgumentException("操作引用未登记字段");
            }
        }
    }

    /**
     * @param type 业务类型
     * @param source 来源表列、请求字段或派生依据，包含实际赋值方
     */
    public record Field(String type, String source) {
        /** 拒绝无类型或未定位来源的字段。 */
        public Field {
            if (type == null || type.isBlank() || source == null || source.isBlank()) {
                throw new IllegalArgumentException("字段类型和来源必填");
            }
        }
    }

    /**
     * @param readable 服务端可返回字段，仍受实际授权约束
     * @param writable 允许调用方提交的业务字段
     */
    public record Access(Set<String> readable, Set<String> writable) {
        /**
         * @param values 绑定 DTO 前的原始请求对象，保留未知字段
         * @param prefix 此请求在逻辑模型中的路径前缀，根节点传空串
         * @return 仅当每个提交路径都在写入声明内时返回 true，容器本身须有已声明的子字段
         */
        public boolean accepts(Map<?,?> values, String prefix) {
            for (var entry : values.entrySet()) {
                if (!(entry.getKey() instanceof String key) || key.isEmpty() || key.equals("*")) return false;
                String path = declaredPath(writable,prefix,key);
                if(key.contains(".") && !path.equals(prefix+"*"))return false;
                if (writable.contains(path)) {
                    if (containsNestedValues(entry.getValue())) return false;
                    continue;
                }
                String childPrefix = path + ".";
                if (writable.stream().noneMatch(field -> field.startsWith(childPrefix))) return false;
                if (entry.getValue() == null) continue;
                if (entry.getValue() instanceof Map<?,?> child && accepts(child,childPrefix)) continue;
                if (entry.getValue() instanceof java.util.List<?> children && children.stream()
                        .allMatch(item -> item instanceof Map<?,?> child && accepts(child,childPrefix))) continue;
                return false;
            }
            return true;
        }

        /**
         * @param values 授权后得到的业务结果，可含空值
         * @param prefix 结果在模型中的路径前缀，列表元素使用相同前缀
         * @return 新的结果映射，保留已声明的叶字段和受限明细集合
         */
        public Map<String,Object> project(Map<?,?> values,String prefix) {
            Map<String,Object> result = new java.util.LinkedHashMap<>();
            values.forEach((rawKey,value) -> {
                if (!(rawKey instanceof String key) || key.isEmpty() || key.equals("*")) return;
                String path = declaredPath(readable,prefix,key);
                if(key.contains(".") && !path.equals(prefix+"*"))return;
                if (readable.contains(path)) {
                    if (containsNestedValues(value)) {
                        throw new IllegalStateException("声明叶字段不得返回未登记的复合值");
                    }
                    result.put(key,value);
                    return;
                }
                String childPrefix = path + ".";
                if (readable.stream().noneMatch(field -> field.startsWith(childPrefix))) return;
                if (value == null) result.put(key,null);
                if (value instanceof Map<?,?> child) result.put(key,project(child,childPrefix));
                if (value instanceof java.util.List<?> children) {
                    result.put(key,children.stream().map(item -> {
                        if (!(item instanceof Map<?,?> child)) throw new IllegalStateException("结果明细与字段声明不一致");
                        return project(child,childPrefix);
                    }).toList());
                }
            });
            return result;
        }

        /** 字典条目的动态键只在显式声明的星号节点生效，键的领域规则仍由所属用例校验。 */
        private static String declaredPath(Set<String> paths,String prefix,String key) {
            String exact=prefix+key;
            if(!key.contains(".") && (paths.contains(exact)||paths.stream().anyMatch(path->path.startsWith(exact+"."))))return exact;
            String wildcard=prefix+"*.";
            return paths.contains(prefix+"*") || paths.stream().anyMatch(path->path.startsWith(wildcard)) ? prefix+"*" : prefix+key;
        }

        /** 标量列表可作为一个叶字段；对象、映射及对象列表须分别声明其子字段。 */
        private static boolean containsNestedValues(Object value) {
            return value instanceof Map<?,?> || value instanceof java.util.Collection<?> items
                    && items.stream().anyMatch(item -> item instanceof Map<?,?> || item instanceof java.util.Collection<?>);
        }

        /** 冻结读写集合，防止运行中扩大操作上限。 */
        public Access {
            readable = Set.copyOf(readable);
            writable = Set.copyOf(writable);
        }
    }
}
