package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** RN-50: the per-IP limit on /auth/* works through the real filter chain, answers 429 and does not touch other routes. */
@TestPropertySource(properties = "app.auth.auth-requests-per-minute=3")
class RateLimitIntegrationTest extends ApiTestSupport {

    @Test
    void theFourthAuthRequestInAMinuteIsRefused() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(json(post("/auth/login"), "{\"email\":\"nobody@example.com\",\"password\":\"Wrong-Password-123\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(json(post("/auth/login"), "{\"email\":\"nobody@example.com\",\"password\":\"Wrong-Password-123\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // refresh shares the same per-IP budget
        assertThat(mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"x\"}")).andReturn().getResponse().getStatus()).isEqualTo(429);
        // other routes are not limited
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
