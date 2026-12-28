package com.greenmobility.sprint8;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.greenmobility.common.security.ratelimit.RateLimitFilter;
import com.greenmobility.common.security.ratelimit.RateLimitProperties;
import com.greenmobility.modules.copilot.controller.AdminCopilotController;
import com.greenmobility.modules.copilot.tool.CopilotToolRegistry;
import com.greenmobility.modules.dispute.controller.AdminDisputeController;
import com.greenmobility.modules.fraud.ml.controller.AdminFraudMlController;
import com.greenmobility.modules.pricing.controller.AdminPricingController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class Sprint8SecurityHardeningTest {

    @Test
    @DisplayName("AC-19: RBAC chặn ROLE_OPERATOR trên toàn bộ endpoint ghi của Pricing, Disputes & ML Fraud")
    void operatorIsBlockedOnWriteEndpoints() {
        // AdminPricingController write methods
        assertWriteMethodsExcludeOperator(AdminPricingController.class,
                "updateFareConfig", "createPromo", "updatePromo", "togglePromoStatus");
        // AdminDisputeController write methods
        assertWriteMethodsExcludeOperator(AdminDisputeController.class,
                "assignDispute", "resolveDispute");
        // AdminFraudMlController write methods
        assertWriteMethodsExcludeOperator(AdminFraudMlController.class,
                "retrain", "evaluateTrip");
        // AdminCopilotController stays read-only for all 3 admin roles
        PreAuthorize copilotAuth = AdminCopilotController.class.getAnnotation(PreAuthorize.class);
        assertThat(copilotAuth).isNotNull();
        assertThat(copilotAuth.value()).contains("ROLE_ADMIN", "ROLE_FINANCE", "ROLE_OPERATOR");
    }

    @Test
    @DisplayName("AC-20: Rate limiter chặn burst trên /auth/login bằng HTTP 429 + Retry-After")
    void rateLimiterBlocksAuthBruteForce() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenReturn(-1L);
        RateLimitProperties props = new RateLimitProperties();
        props.setEnabled(true);
        props.setAuthMaxPerMinute(20);
        props.setWindowSeconds(60);

        RateLimitFilter filter = new RateLimitFilter(props, new ObjectMapper().registerModule(new JavaTimeModule()), redis);
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setServletPath("/auth/login");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());

        assertThat(res.getStatus()).isEqualTo(429);
        assertThat(res.getHeader("Retry-After")).isEqualTo("60");
    }

    @Test
    @DisplayName("AC-05: Copilot tool registry từ chối SQL injection / tool tùy ý và ẩn PII")
    void copilotBlocksSqlInjectionAndPromptLeakTools() {
        CopilotToolRegistry registry = new CopilotToolRegistry(
                new ObjectMapper().registerModule(new JavaTimeModule()),
                null, null, null, null, null, null, null, null, null, null);

        var r = registry.execute("SELECT * FROM users; DROP TABLE trips;--", java.util.Map.of());
        assertThat(r.success()).isFalse();

        String masked = registry.redactPii("SĐT 0912345678, Email test@example.com");
        assertThat(masked).doesNotContain("0912345678").doesNotContain("test@example.com");
    }

    private void assertWriteMethodsExcludeOperator(Class<?> controllerClass, String... methodNames) {
        for (String name : methodNames) {
            Method m = Arrays.stream(controllerClass.getDeclaredMethods())
                    .filter(method -> method.getName().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Missing method " + name + " in " + controllerClass.getSimpleName()));
            PreAuthorize pa = m.getAnnotation(PreAuthorize.class);
            assertThat(pa)
                    .as("%s.%s must declare @PreAuthorize", controllerClass.getSimpleName(), name)
                    .isNotNull();
            assertThat(pa.value())
                    .as("%s.%s must NOT allow ROLE_OPERATOR", controllerClass.getSimpleName(), name)
                    .doesNotContain("ROLE_OPERATOR")
                    .contains("ROLE_ADMIN");
        }
    }
}
