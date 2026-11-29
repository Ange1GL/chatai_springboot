package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimitFilterTest {

    private int call(RateLimitFilter filter, String path, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void refusesTheRequestsOverTheLimitPerIp() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(3);
        for (int i = 0; i < 3; i++) {
            assertThat(call(filter, "/auth/login", "10.0.0.1")).isEqualTo(200);
        }
        assertThat(call(filter, "/auth/login", "10.0.0.1")).isEqualTo(429);
        assertThat(call(filter, "/auth/refresh", "10.0.0.1")).isEqualTo(429); // the limit is per IP, not per route
        assertThat(call(filter, "/auth/login", "10.0.0.2")).isEqualTo(200); // another client is not affected
    }

    @Test
    void onlyTouchesTheAuthRoutes() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1);
        for (int i = 0; i < 5; i++) {
            assertThat(call(filter, "/admin/users", "10.0.0.1")).isEqualTo(200);
        }
    }

    @Test
    void zeroSwitchesItOff() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(0);
        for (int i = 0; i < 50; i++) {
            assertThat(call(filter, "/auth/login", "10.0.0.1")).isEqualTo(200);
        }
    }
}
