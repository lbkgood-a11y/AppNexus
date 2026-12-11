package com.appnexus.platform.security;
import com.appnexus.platform.persistence.identity.integration.PartnerClientAuthorityMapper;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthentication;
import org.springframework.web.filter.OncePerRequestFilter;

/** 外部机密客户端统一调用门禁：共享每分钟 60 次、追踪与审计，不保存请求正文或原始 URL。 */
public final class PartnerCallFilter extends OncePerRequestFilter {
    private final PartnerClientAuthorityMapper statements;

    
    private final StringRedisTemplate redis;
    private static final DefaultRedisScript<Long> COUNT=new DefaultRedisScript<>(
        "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],60) end; return n",Long.class);
    public PartnerCallFilter(StringRedisTemplate redis,PartnerClientAuthorityMapper statements){this.statements=statements;this.redis=redis;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException{
        var auth=SecurityContextHolder.getContext().getAuthentication();
        if(!(auth instanceof BearerTokenAuthentication bearer)||auth.getAuthorities().stream().noneMatch(value->value.getAuthority().equals("PARTNER_CLIENT"))){chain.doFilter(request,response);return;}
        String client=(String)bearer.getTokenAttributes().get("clientId"),tenant=(String)bearer.getTokenAttributes().get("tenantId");
        // 组合应用在安全链前已设定服务端关联标识，不读取客户端自报的 X-Trace-Id。
        String trace=Objects.requireNonNull(response.getHeader("X-Trace-Id"));
        String path=request.getRequestURI().substring(request.getContextPath().length());
        String operation=path.startsWith("/v1/dictionaries/")?"dictionaries.items:read":path.startsWith("/v1/dictionary-item-references")?"dictionary.references":"partner.unknown";
        Long auditId;
        try{
            // 先持久化开始记录，再进入业务；崩溃时 status=0 表示未确认结果，不能伪造成功。
            var beginning=new PartnerClientAuthorityMapper.Start(tenant,client,operation,trace);statements.start(beginning);
            auditId=Objects.requireNonNull(beginning.getId());
            Long count=redis.execute(COUNT,List.of("appnexus:partner:rate:"+client));
            if(count==null||count>60){response.setHeader("Retry-After","60");SecurityProblem.write(response,count==null?503:429,count==null?"HTTP_SERVICE_UNAVAILABLE":"HTTP_RATE_LIMITED");}
            else chain.doFilter(request,response);
            statements.statement1(response.getStatus(),auditId);
            org.slf4j.LoggerFactory.getLogger(getClass()).info("partner call completed client={} operation={} status={}",client,operation,response.getStatus());
        }catch(org.springframework.dao.DataAccessException unavailable){if(response.isCommitted())throw unavailable;SecurityProblem.write(response,503,"HTTP_SERVICE_UNAVAILABLE");}
    }
}
