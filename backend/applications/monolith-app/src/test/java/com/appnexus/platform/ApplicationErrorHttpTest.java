package com.appnexus.platform;

import com.appnexus.platform.bootstrap.error.ApplicationErrorController;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.webmvc.error.DefaultErrorAttributes;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 在 MVC 边界验证 Servlet 错误分派生成受控响应，普通请求不能读取错误上下文。 */
class ApplicationErrorHttpTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
        new ApplicationErrorController(new DefaultErrorAttributes(), new WebProperties()))
        .addPlaceholderValue("spring.web.error.path", "/error").build();

    @Test
    void serverErrorReturnsSafeProblemAndCorrelationId() throws Exception {
        mvc.perform(get("/error").with(request -> {
            request.setDispatcherType(DispatcherType.ERROR);
            return request;
        }).requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
            .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("private detail"))
            .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/private/resource"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.code").value("HTTP_SYSTEM_FAILURE"))
            .andExpect(jsonPath("$.traceId").isString())
            .andExpect(content().string(not(containsString("private"))));
    }

    @Test
    void deniedDispatchPreservesStatus() throws Exception {
        mvc.perform(get("/error").with(request -> {
            request.setDispatcherType(DispatcherType.ERROR);
            return request;
        }).requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 403))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("HTTP_ACCESS_DENIED"))
            .andExpect(jsonPath("$.traceId").doesNotExist());
    }

    @Test
    void directRequestCannotReadErrorAttributes() throws Exception {
        mvc.perform(get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("HTTP_RESOURCE_UNAVAILABLE"))
            .andExpect(jsonPath("$.traceId").doesNotExist());
    }
}
