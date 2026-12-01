package com.appnexus.platform;

import com.appnexus.error.AppException;
import com.appnexus.contracts.data.DataContract;
import com.appnexus.contracts.printing.PrintRejection;
import com.appnexus.platform.bootstrap.error.ProtocolRejectionAdvice;
import com.appnexus.platform.bootstrap.error.ErrorResponseAdvice;
import com.appnexus.platform.bootstrap.error.AppExceptionAdvice;
import com.appnexus.persistence.mybatis.GuardedScope;
import com.appnexus.platform.persistence.TenantSqlInterceptor;
import java.sql.Connection;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.anyString;
import java.util.Map;
import java.util.UUID;
import org.apache.ibatis.annotations.Param;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 验证统一抛出入口的参数校验，以及真实 MVC 异常转换。 */
class AppExceptionHttpTest {
    private enum State { APPROVED }
    private enum Reason { INTERNAL_RULE_MISSING }

    private static final AppException.Definition CONFLICT = new AppException.Definition(
        "TEST_STATE_CONFLICT", AppException.Kind.CONFLICT, Map.of("currentStatus", State.class));

    private static final AppException.Definition CONTRACT = new AppException.Definition(
        "TEST_SCOPE_CONTRACT", AppException.Kind.EXECUTION_CONTRACT, Map.of());

    private final org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders.standaloneSetup(new Faults())
        .setControllerAdvice(new AppExceptionAdvice(), new ProtocolRejectionAdvice(), new ErrorResponseAdvice()).build();

    @Test
    void businessFailureCarriesTypedPublicParameter() throws Exception {
        mvc.perform(get("/test/conflict"))
            .andExpect(status().isConflict())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("TEST_STATE_CONFLICT"))
            .andExpect(jsonPath("$.params.currentStatus").value("APPROVED"));
    }

    @Test
    void wrappedContractFailureHidesInternalReason() throws Exception {
        mvc.perform(get("/test/contract"))
            .andExpect(status().isInternalServerError())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.code").value("TEST_SCOPE_CONTRACT"))
            .andExpect(jsonPath("$.traceId").isString())
            .andExpect(jsonPath("$.params").doesNotExist())
            .andExpect(content().string(not(containsString("INTERNAL_RULE_MISSING"))))
            .andExpect(content().string(not(containsString("private detail"))));
    }

    @Test
    void publishedProtocolFailurePreservesCodeAndStatus() throws Exception {
        mvc.perform(get("/test/protocol"))
            .andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.code").value("PRINT_OUTPUT_NOT_FOUND"))
            .andExpect(jsonPath("$.detail").doesNotExist());
    }

    @Test
    void dataContractFailurePreservesField() throws Exception {
        mvc.perform(get("/test/field"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DATA_FIELD_TYPE_INVALID"))
            .andExpect(jsonPath("$.field").value("quantity"));
    }

    @Test
    void legacyErrorMapUsesUniformResponseAndKeepsItsCode() throws Exception {
        mvc.perform(get("/test/legacy"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.code").value("TEST_STORAGE_UNAVAILABLE"))
            .andExpect(jsonPath("$.traceId").isString());
    }

    @Test
    void successfulMapRemainsARegularResponse() throws Exception {
        mvc.perform(get("/test/success"))
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("EXAMPLE_RESULT"))
            .andExpect(jsonPath("$.type").doesNotExist());
    }

    @Test
    void unavailableOnlineCatalogDoesNotReplaceOriginalError() throws Exception {
        var catalog = mock(com.appnexus.platform.configuration.ErrorMessageManagement.class);
        org.mockito.Mockito.when(catalog.published("TEST_STATE_CONFLICT", 409))
            .thenThrow(new IllegalStateException("internal-storage-operation"));
        var mvc = MockMvcBuilders.standaloneSetup(new Faults())
            .setControllerAdvice(new AppExceptionAdvice(), new ErrorResponseAdvice(catalog)).build();
        mvc.perform(get("/test/conflict"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("TEST_STATE_CONFLICT"))
            .andExpect(jsonPath("$.params.currentStatus").value("APPROVED"))
            .andExpect(jsonPath("$.messages").doesNotExist())
            .andExpect(content().string(not(containsString("internal-storage-operation"))));
    }

    @Test
    void publicParametersMustMatchTheDefinition() {
        assertThrows(IllegalArgumentException.class, () -> AppException.of(CONFLICT, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> AppException.of(CONFLICT, Map.of("currentStatus", "APPROVED")));
        assertThrows(IllegalArgumentException.class, () -> AppException.of(CONTRACT, Map.of()));
    }

    @ParameterizedTest
    @CsvSource({"fallback,INVALID_READ_FALLBACK_DECLARATION", "catalog,INVALID_CATALOG_PUBLICATION_DECLARATION",
        "service,SERVICE_TENANT_BINDING_MISSING"})
    void invalidMapperDeclarationBlocksSqlAndReturnsControlledFailure(String path, String internalReason) throws Exception {
        var connection = mock(Connection.class);
        var configuration = new Configuration();
        configuration.addInterceptor(new TenantSqlInterceptor(null, null, null));
        configuration.addMapper(InvalidScopeMapper.class);
        var factory = new SqlSessionFactoryBuilder().build(configuration);
        try (var session = factory.openSession(connection)) {
            var mvc = MockMvcBuilders.standaloneSetup(new MapperFault(session.getMapper(InvalidScopeMapper.class)))
                .setControllerAdvice(new AppExceptionAdvice(), new ProtocolRejectionAdvice(), new ErrorResponseAdvice()).build();
            mvc.perform(get("/test/mapper/" + path))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("PERSISTENCE_SCOPE_CONTRACT_VIOLATION"))
                .andExpect(jsonPath("$.traceId").isString())
                .andExpect(content().string(not(containsString(internalReason))));
        }
        verify(connection, never()).prepareStatement(anyString());
    }

    /** 故意构造缺声明、声明互斥和缺 SQL 绑定的 Mapper，门禁必须在 JDBC 之前拒绝。 */
    interface InvalidScopeMapper {
        @GuardedScope(readFallback = "predicate")
        @Select("select 1")
        int load();

        @GuardedScope(tenant = "tenant", catalogPublication = "publish", recordId = "record")
        @Select("select 1")
        int invalidCatalog(@Param("tenant") UUID tenant);

        @GuardedScope(tenant = "tenant", serviceOperation = "read", serviceKeys = "key", serviceRead = true)
        @Select("select 1")
        int missingServiceTenantBinding(@Param("tenant") UUID tenant, @Param("key") String key);
    }

    @RestController
    static class MapperFault {
        private final InvalidScopeMapper mapper;

        MapperFault(InvalidScopeMapper mapper) {
            this.mapper = mapper;
        }

        @GetMapping("/test/mapper/fallback")
        int load() {
            return mapper.load();
        }

        @GetMapping("/test/mapper/catalog")
        int catalog() {
            return mapper.invalidCatalog(UUID.randomUUID());
        }

        @GetMapping("/test/mapper/service")
        int service() {
            return mapper.missingServiceTenantBinding(UUID.randomUUID(), "key");
        }
    }

    @RestController
    static class Faults {
        @GetMapping("/test/legacy")
        org.springframework.http.ResponseEntity<Map<String,Object>> legacy() {
            return org.springframework.http.ResponseEntity.status(503)
                .body(Map.of("status", 503, "code", "TEST_STORAGE_UNAVAILABLE"));
        }

        @GetMapping("/test/success")
        Map<String,Object> success() {
            return Map.of("status", 200, "code", "EXAMPLE_RESULT");
        }

        @GetMapping("/test/protocol")
        void protocol() {
            throw new PrintRejection("PRINT_OUTPUT_NOT_FOUND", 404);
        }

        @GetMapping("/test/field")
        void field() {
            throw new DataContract.Violation("quantity", "DATA_FIELD_TYPE_INVALID");
        }

        @GetMapping("/test/conflict")
        void conflict() {
            throw AppException.of(CONFLICT, Map.of("currentStatus", State.APPROVED));
        }

        @GetMapping("/test/contract")
        void contract() {
            throw new IllegalStateException("private wrapper",
                AppException.contract(CONTRACT, Reason.INTERNAL_RULE_MISSING, new IllegalStateException("private detail")));
        }
    }
}
