package com.greenmobility.common.security.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.response.ApiResponse;
import com.greenmobility.common.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Atomic Redis Lua sliding-window rate limiter protecting sensitive endpoints:
 * - /auth/**          (authMaxPerMinute per IP)
 * - /trips/share/**   (shareMaxPerMinute per IP)
 * - /admin/copilot/** (copilotMaxPerMinute per authenticated user or IP)
 * Fails open if Redis is unavailable so core availability is preserved.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final String API_PREFIX = "/api/v1";

    private static final DefaultRedisScript<Long> SLIDING_WINDOW_SCRIPT = buildScript();

    private final RateLimitProperties properties;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;

    public record RateLimitRule(String bucketKey, int limit) {}

    @Autowired
    public RateLimitFilter(RateLimitProperties properties,
                           ObjectMapper objectMapper,
                           @Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
    }

    private static DefaultRedisScript<Long> buildScript() {
        String lua = """
                local key = KEYS[1]
                local now = tonumber(ARGV[1])
                local window_ms = tonumber(ARGV[2])
                local limit = tonumber(ARGV[3])
                local member = ARGV[4]
                local ttl_sec = tonumber(ARGV[5])

                redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window_ms)
                local count = redis.call('ZCARD', key)
                if count >= limit then
                    return -1
                end
                redis.call('ZADD', key, now, member)
                redis.call('EXPIRE', key, ttl_sec)
                return count + 1
                """;
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setScriptText(lua);
        script.setResultType(Long.class);
        return script;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!properties.isEnabled() || redisTemplate == null) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = normalizePath(request);
        RateLimitRule rule = resolveRule(path, request);
        if (rule == null || rule.limit() <= 0) {
            filterChain.doFilter(request, response);
            return;
        }

        long windowSec = Math.max(1, properties.getWindowSeconds());
        long windowMs = windowSec * 1000L;
        long nowMs = System.currentTimeMillis();
        String member = nowMs + "-" + UUID.randomUUID();

        Long currentCount;
        try {
            currentCount = redisTemplate.execute(
                    SLIDING_WINDOW_SCRIPT,
                    List.of(rule.bucketKey()),
                    String.valueOf(nowMs),
                    String.valueOf(windowMs),
                    String.valueOf(rule.limit()),
                    member,
                    String.valueOf(windowSec + 5)
            );
        } catch (Exception ex) {
            log.warn("Rate limiter Redis unavailable for key={}, failing open: {}", rule.bucketKey(), ex.getMessage());
            filterChain.doFilter(request, response);
            return;
        }

        if (currentCount == null) {
            filterChain.doFilter(request, response);
            return;
        }

        if (currentCount < 0) {
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(windowSec));
            response.setHeader("X-RateLimit-Limit", String.valueOf(rule.limit()));
            response.setHeader("X-RateLimit-Remaining", "0");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            ApiResponse<Void> body = ApiResponse.error(
                    "Bạn thao tác quá nhanh. Vui lòng thử lại sau ít phút.",
                    "RATE_LIMIT_EXCEEDED",
                    null
            );
            response.getWriter().write(objectMapper.writeValueAsString(body));
            return;
        }

        long remaining = Math.max(0, rule.limit() - currentCount);
        response.setHeader("X-RateLimit-Limit", String.valueOf(rule.limit()));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
        filterChain.doFilter(request, response);
    }

    private String normalizePath(HttpServletRequest request) {
        String path = request.getServletPath();
        if (!StringUtils.hasText(path)) {
            path = request.getRequestURI();
        }
        if (path == null) {
            return "";
        }
        if (path.startsWith(API_PREFIX)) {
            path = path.substring(API_PREFIX.length());
        }
        return path;
    }

    private RateLimitRule resolveRule(String path, HttpServletRequest request) {
        if (path.startsWith("/auth/")) {
            return new RateLimitRule("rl:auth:" + extractClientIp(request), properties.getAuthMaxPerMinute());
        }
        if ("GET".equalsIgnoreCase(request.getMethod()) && path.startsWith("/trips/share/")) {
            return new RateLimitRule("rl:share:" + extractClientIp(request), properties.getShareMaxPerMinute());
        }
        if (path.startsWith("/admin/copilot/")) {
            String principalKey = extractAuthenticatedUserKey(request);
            return new RateLimitRule("rl:copilot:" + principalKey, properties.getCopilotMaxPerMinute());
        }
        return null;
    }

    private String extractClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(xff)) {
            String first = xff.split(",")[0].trim();
            if (StringUtils.hasText(first)) {
                return first;
            }
        }
        String remote = request.getRemoteAddr();
        return StringUtils.hasText(remote) ? remote : "unknown";
    }

    private String extractAuthenticatedUserKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof UserPrincipal principal) {
            return principal.getId().toString();
        }
        return extractClientIp(request);
    }
}
