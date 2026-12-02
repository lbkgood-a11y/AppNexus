package com.appnexus.platform;

import com.appnexus.contracts.businessobject.BusinessObjects;
import com.appnexus.platform.authorization.DataAccessCatalog;
import com.appnexus.platform.authorization.DataGrantRules;
import com.appnexus.platform.authorization.DataScopeAuthorization.ScopeType;
import com.appnexus.platform.authorization.PermissionCatalog;
import com.appnexus.platform.persistence.businessobject.configuration.JacksonConfigurationCodec;
import com.appnexus.platform.persistence.platformscope.DataGrantPolicySupport;
import com.appnexus.platform.persistence.platformscope.DeclarationReferenceMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import org.apache.ibatis.cursor.Cursor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 启动时核对当前声明与平台持久化配置的引用，供滚动发布期间定位迁移需求。 */
@Configuration(proxyBeanMethods = false)
public class DeclarationReferenceValidation {
    private static final Logger LOG = LoggerFactory.getLogger(DeclarationReferenceValidation.class);

    /**
     * 在应用接收请求前执行数据库只读核对；不读历史发布版本，也不自动改写存量配置。
     * @param providers 唯一业务对象声明提供者
     * @param catalog 由声明派生的统一数据权限目录
     * @param mapper 只能在指定只读事务使用的固定查询
     * @param manager 组合应用的数据库事务管理器
     * @return 初始化回调；不兼容或无法解析的配置只记录分类和行数
     */
    @Bean SmartInitializingSingleton validateDeclarationReferences(List<BusinessObjects.Provider> providers,
            DataAccessCatalog catalog, DeclarationReferenceMapper mapper, PlatformTransactionManager manager) {
        return () -> {
            var declarations = providers.stream().map(BusinessObjects.Provider::descriptor)
                .collect(Collectors.toMap(BusinessObjects.Descriptor::objectType, descriptor -> descriptor));
            var codec = new JacksonConfigurationCodec();
            var transaction = new TransactionTemplate(manager);
            transaction.setName("businessObjectDeclarationScan");
            transaction.setReadOnly(true);
            var findings = new TreeMap<String, Long>();
            transaction.executeWithoutResult(status -> {
                findings.put("enabled-encoder", count(mapper.enabledCoding(), row -> {
                    var object = declarations.get(row.get("object_type"));
                    return object != null && object.codingFields().stream()
                        .anyMatch(field -> field.field().equals(row.get("field_key"))) ? 0 : 1;
                }));
                findings.put("published-binding", count(mapper.publishedBindings(), row -> {
                    var object = declarations.get(row.get("object_type"));
                    var bindings = codec.bindings(row.get("snapshot"));
                    return bindings == null || bindings.stream().anyMatch(binding ->
                        binding == null || object == null || object.operations().stream().noneMatch(operation ->
                            operation.operationCode().equals(binding.operationCode()))
                        || binding.conditions().stream().anyMatch(condition -> object.fields().stream()
                            .noneMatch(field -> field.key().equals(condition.field())))) ? 1 : 0;
                }));
                findings.put("role-override", count(mapper.roleOverrides(), row -> invalidOverride(catalog, row)));
                findings.put("member-override", count(mapper.memberOverrides(), row -> invalidOverride(catalog, row)));
                findings.put("role-default", count(mapper.roleDefaults(), row -> invalidDefaults(catalog, row)));
                findings.put("member-default", count(mapper.memberDefaults(), row -> invalidDefaults(catalog, row)));
            });
            findings.forEach((source, count) -> {
                if (count > 0) LOG.warn("BUSINESS_OBJECT_DECLARATION_MIGRATION_REQUIRED source={} count={}", source, count);
            });
        };
    }

    /** 每类仅记录计数，避免在启动日志输出租户身份、业务事实及规则取值。 */
    private static long count(Cursor<Map<String, Object>> rows, ToLongFunction<Map<String, Object>> check) {
        try (rows) {
            long invalid = 0;
            for (var row : rows) {
                try {
                    invalid += check.applyAsLong(row);
                } catch (IllegalStateException invalidSnapshot) {
                    invalid++;
                }
            }
            return invalid;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static long invalidOverride(DataAccessCatalog catalog, Map<String, Object> row) {
        var dimensions = catalog.dimensions((String) row.get("code"), (String) row.get("resource_type"));
        return hasMissingDimension(DataGrantPolicySupport.decode(row.get("rules")), dimensions) ? 1 : 0;
    }

    private static long invalidDefaults(DataAccessCatalog catalog, Map<String, Object> row) {
        var defaults = DataGrantPolicySupport.decodeObjectScopes(row.get("defaults_json"));
        for (var entry : defaults.entrySet()) {
            if (entry.getValue().scopeType() != ScopeType.RULES) continue;
            var dimensions = catalog.list(PermissionCatalog.ScopeType.TENANT).stream()
                .filter(object -> object.resources().getFirst().resource().equals(entry.getKey()))
                .flatMap(object -> object.dimensions().stream()).toList();
            // 对象默认范围跨操作继承，核对主资源级声明；操作覆盖继续核对各自支持的维度。
            if (hasMissingDimension(entry.getValue().rules(), dimensions)) return 1;
        }
        return 0;
    }

    private static boolean hasMissingDimension(List<DataGrantRules.Rule> rules,
            List<BusinessObjects.DataDimension> dimensions) {
        return rules.stream().flatMap(rule -> rule.conditions().stream()).anyMatch(condition ->
            dimensions.stream().noneMatch(dimension -> dimension.field().equals(condition.field())));
    }
}
