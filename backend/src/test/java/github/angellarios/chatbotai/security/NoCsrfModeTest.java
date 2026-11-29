package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** The mode WITHOUT CSRF (the dev profile): Postman and curl log in and use the Bearer token from the body, no CSRF ceremony. */
@TestPropertySource(properties = {
        "app.web-security.csrf.enabled=false",
        "app.web-security.tokens-in-body=true",
        "app.web-security.cookie.secure=false"})
class NoCsrfModeTest extends ApiTestSupport {

    @BeforeEach
    void setUp() {
        createUser(UserRole.ADMIN, "owner@example.com");
    }

    @Test
    void postmanStyleCallsNeedNoCsrfTokenAndGetTheTokensInTheBody() throws Exception {
        MvcResult login = loginRaw("owner@example.com", PASSWORD);

        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        String access = read(login, "$.accessToken");
        assertThat(read(login, "$.refreshToken")).isNotBlank();
        mvc.perform(post("/admin/customers/999999/anonymize").header("Authorization", bearer(access))).andExpect(status().isNotFound());   // not 403
        mvc.perform(get("/auth/me").header("Authorization", bearer(access))).andExpect(status().isOk()).andExpect(jsonPath("$.email").value("owner@example.com"));
    }

    @Test
    void theCookiesAreStillSetSoABrowserFlowCanBeTriedLocallyWithoutHttps() throws Exception {
        MvcResult login = loginRaw("owner@example.com", PASSWORD);

        var cookies = login.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).anySatisfy(c -> assertThat(c).startsWith("access_token=").contains("HttpOnly").doesNotContain("Secure"));
        assertThat(cookies).anySatisfy(c -> assertThat(c).startsWith("refresh_token=").contains("Path=/auth"));
    }

    @Test
    void thereIsNoXsrfCookieBecauseThereIsNothingToCheck() throws Exception {
        MvcResult result = mvc.perform(get("/auth/csrf")).andExpect(status().isNoContent()).andReturn();
        assertThat(result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).noneMatch(c -> c.startsWith("XSRF-TOKEN"));
    }

    @Test
    void refreshAndLogoutStillWorkFromTheBodyWithNoCookies() throws Exception {
        MvcResult login = loginRaw("owner@example.com", PASSWORD);
        String refresh = read(login, "$.refreshToken");

        MvcResult rotated = mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + refresh + "\"}")).andExpect(status().isOk()).andReturn();
        String next = read(rotated, "$.refreshToken");
        mvc.perform(json(post("/auth/logout"), "{\"refreshToken\":\"" + next + "\"}")).andExpect(status().isNoContent());
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + next + "\"}")).andExpect(status().isUnauthorized());
    }
}
