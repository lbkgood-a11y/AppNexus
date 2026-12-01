package com.appnexus.platform.security;

import com.appnexus.platform.configuration.ErrorMessageManagement;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.web.util.WebUtils;
import java.io.IOException;
import java.util.LinkedHashMap;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

/** 在 MVC 之外生成平台安全错误响应，保留调用方设置的认证及限流响应头。 */
final class SecurityProblem {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SecurityProblem() { }

    /** @param response 尚未提交的响应 @param status 已决定的 HTTP 状态 @param code 固定公开错误码 @throws IOException 客户端连接不可写 */
    static void write(HttpServletResponse response, int status, String code) throws IOException {
        write(response, status, code, null);
    }

    /**
     * 仅接受调用点提供的公开码与受控短标题，不接收请求数据或异常原文。
     * @param response 尚未提交的响应
     * @param status 已决定的 HTTP 状态
     * @param code 固定公开错误码
     * @param title 可为空的协议兼容标题
     * @throws IOException 客户端连接不可写
     */
    static void write(HttpServletResponse response, int status, String code, String title) throws IOException {
        var body = new LinkedHashMap<String, Object>();
        body.put("status", status);
        if (title != null) body.put("title", title);
        body.put("code", code);
        var publication = WebUtils.getNativeResponse(response, PublicationResponse.class);
        if (publication != null) {
            try {
                var active = publication.messages.published(code, status);
                if (active != null) body.put("messages", active);
            } catch (RuntimeException unavailable) {
                // 文案存储故障时仍须按已决定的状态和协议头返回拒绝。
            }
        }
        response.resetBuffer();
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader("Cache-Control", "no-store");
        response.getWriter().write(JSON.writeValueAsString(body));
    }

    /** 按请求携带发布文案查询器，避免在安全异常出口共享可变全局状态。 */
    static final class PublicationResponse extends HttpServletResponseWrapper {
        private final ErrorMessageManagement messages;

        /** @param response 当前请求的原响应 @param messages 按公开码和状态查询已发布模板 */
        PublicationResponse(HttpServletResponse response, ErrorMessageManagement messages) {
            super(response);
            this.messages = messages;
        }
    }
}
