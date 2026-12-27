package com.greenmobility.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.greenmobility.common.security.ratelimit.RateLimitFilter;
import com.greenmobility.common.security.ratelimit.RateLimitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitFilterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private RateLimitProperties properties;
    private ObjectMapper objectMapper;
    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        properties = new RateLimitProperties();
        properties.setEnabled(true);
        properties.setAuthMaxPerMinute(20);
        properties.setShareMaxPerMinute(60);
        properties.setCopilotMaxPerMinute(30);
        properties.setWindowSeconds(60);

        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        filter = new RateLimitFilter(properties, objectMapper, redisTemplate);
    }

    @Test
    @DisplayName("Request trong ngưỡng trên /auth/login được cho qua kèm header X-RateLimit-*")
    void authWithinLimitPassesWithHeaders() throws Exception {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(5L);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setServletPath("/auth/login");
        req.setRemoteAddr("127.0.0.1");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(res.getHeader("X-RateLimit-Limit")).isEqualTo("20");
        assertThat(res.getHeader("X-RateLimit-Remaining")).isEqualTo("15");
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    @DisplayName("Request vượt ngưỡng trên /auth/login trả 429 + Retry-After + RATE_LIMIT_EXCEEDED")
    void authExceedingLimitReturns429() throws Exception {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(-1L);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setServletPath("/auth/login");
        req.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(429);
        assertThat(res.getHeader("Retry-After")).isEqualTo("60");
        assertThat(res.getHeader("X-RateLimit-Remaining")).isEqualTo("0");
        assertThat(res.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");
        assertThat(chain.getRequest()).isNull();
    }

    @Test
    @DisplayName("Endpoint không thuộc danh sách giới hạn bỏ qua Redis hoàn toàn")
    void unmatchedPathBypassesRedis() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/trips/current");
        req.setServletPath("/trips/current");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("Khi Redis lỗi, filter fail-open để không làm gián đoạn dịch vụ")
    void redisFailureFailsOpen() throws Exception {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("Redis connection refused"));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/trips/share/abc123");
        req.setServletPath("/trips/share/abc123");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
    }

    @Test
    @DisplayName("Khi tắt rate limit (enabled=false), request đi qua không gọi Redis")
    void disabledRateLimitBypassesRedis() throws Exception {
        properties.setEnabled(false);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setServletPath("/auth/login");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);

        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(redisTemplate);
    }
}
