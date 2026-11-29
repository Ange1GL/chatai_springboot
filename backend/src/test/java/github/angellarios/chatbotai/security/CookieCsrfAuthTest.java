package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.UserRole;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The mode WITH CSRF: tokens in HttpOnly cookies, nothing in the JSON body, and every request that relies on a cookie must prove it
 * comes from our own page by echoing the XSRF-TOKEN cookie in the X-XSRF-TOKEN header. (The mode without CSRF is {@link NoCsrfModeTest}.)
 */
@TestPropertySource(properties = {
        "app.web-security.csrf.enabled=true",
        "app.web-security.tokens-in-body=false",
        "app.web-security.cookie.secure=true",
        "app.web-security.cookie.same-site=Lax"})
class CookieCsrfAuthTest extends ApiTestSupport {

    static final String XSRF = "xsrf-test-token-0123456789";

    @BeforeEach
    void setUp() {
        createUser(UserRole.ADMIN, "owner@example.com");
    }

    // ---------------------------------------------------------------- helpers

    /** A browser request: the XSRF cookie, and optionally the header. */
    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN", XSRF)).header("X-XSRF-TOKEN", XSRF);
    }

    private MvcResult login() throws Exception {
        return mvc.perform(json(withCsrf(post("/auth/login")), "{\"email\":\"owner@example.com\",\"password\":\"" + PASSWORD + "\"}")).andReturn();
    }

    private static String cookieHeader(MvcResult result, String name) {
        return result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream().filter(h -> h.startsWith(name + "=")).findFirst().orElse(null);
    }

    private static String valueOf(MvcResult result, String name) {
        String header = cookieHeader(result, name);
        assertThat(header).as("Set-Cookie " + name).isNotNull();
        return header.substring(name.length() + 1, header.indexOf(';'));
    }

    // ---------------------------------------------------------------- the CSRF cookie

    @Test
    void theCsrfEndpointHandsOutAReadableCookie() throws Exception {
        MvcResult result = mvc.perform(get("/auth/csrf")).andExpect(status().isNoContent()).andReturn();

        String header = cookieHeader(result, "XSRF-TOKEN");
        assertThat(header).as("Set-Cookie headers: " + result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).isNotNull().doesNotContain("HttpOnly")        // JavaScript must read it to copy it into the header
                .contains("Secure", "Path=/");          // SameSite is checked over real HTTP in CookieAttributesOverHttpTest (MockMvc does not print it)
    }

    @Test
    void anUnsafeRequestWithoutTheHeaderIsRefusedAndSoIsAWrongOne() throws Exception {
        mvc.perform(json(post("/auth/login").cookie(new Cookie("XSRF-TOKEN", XSRF)), "{\"email\":\"owner@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(json(post("/auth/login").cookie(new Cookie("XSRF-TOKEN", XSRF)).header("X-XSRF-TOKEN", "another-value"),
                        "{\"email\":\"owner@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(json(post("/auth/login").header("X-XSRF-TOKEN", XSRF), "{\"email\":\"owner@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isForbidden());                                               // a header with no cookie proves nothing
    }

    // ---------------------------------------------------------------- login and the auth cookies

    @Test
    void loginSetsHttpOnlySecureCookiesAndTheBodyCarriesNoToken() throws Exception {
        MvcResult result = login();

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String access = cookieHeader(result, "access_token");
        assertThat(access).contains("HttpOnly", "Secure", "SameSite=Lax", "Path=/", "Max-Age=900");
        String refresh = cookieHeader(result, "refresh_token");
        assertThat(refresh).contains("HttpOnly", "Secure", "SameSite=Lax", "Path=/auth", "Max-Age=604800");   // only sent to /auth/*
        String body = result.getResponse().getContentAsString();
        assertThat(body).doesNotContain("accessToken", "refreshToken", valueOf(result, "access_token"), valueOf(result, "refresh_token"));
        assertThat(body).contains("\"expiresIn\":900").contains("owner@example.com");
    }

    @Test
    void theAccessCookieAuthenticatesRequestsAndNeedsNoCsrfToReadButABadCookieIsRefused() throws Exception {
        String access = valueOf(login(), "access_token");

        mvc.perform(get("/auth/me").cookie(new Cookie("access_token", access))).andExpect(status().isOk()).andExpect(jsonPath("$.email").value("owner@example.com"));
        mvc.perform(get("/auth/me").cookie(new Cookie("access_token", "forged.token.value"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void anUnsafeRequestThatReliesOnTheCookieNeedsTheCsrfHeaderButABearerHeaderDoesNot() throws Exception {
        String access = valueOf(login(), "access_token");
        Cookie cookie = new Cookie("access_token", access);

        // 403 = stopped by CSRF; 404 = passed CSRF and security, and the customer does not exist
        mvc.perform(post("/admin/customers/999999/anonymize").cookie(cookie)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(withCsrf(post("/admin/customers/999999/anonymize")).cookie(cookie)).andExpect(status().isNotFound());
        // a request that names its own token has no ambient credential to forge (Postman, mobile apps, services)
        mvc.perform(post("/admin/customers/999999/anonymize").header("Authorization", bearer(access))).andExpect(status().isNotFound());
        // ...and a bogus Bearer header does not smuggle the cookie past CSRF: the header is what authenticates, and it is invalid
        mvc.perform(post("/admin/customers/999999/anonymize").cookie(cookie).header("Authorization", "Bearer forged")).andExpect(status().isUnauthorized());
    }

    @Test
    void aStaleAccessCookieDoesNotStopYouFromLoggingInAgain() throws Exception {
        mvc.perform(json(withCsrf(post("/auth/login")).cookie(new Cookie("access_token", "stale.invalid.cookie")),
                        "{\"email\":\"owner@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- refresh

    @Test
    void refreshRotatesBothCookiesAndASpentTokenRevokesTheWholeLoginAndClearsTheCookies() throws Exception {
        MvcResult login = login();
        String refresh = valueOf(login, "refresh_token");

        MvcResult rotated = mvc.perform(withCsrf(post("/auth/refresh")).cookie(new Cookie("refresh_token", refresh))).andExpect(status().isOk()).andReturn();
        String next = valueOf(rotated, "refresh_token");
        assertThat(next).isNotEqualTo(refresh);
        assertThat(valueOf(rotated, "access_token")).isNotBlank();
        assertThat(rotated.getResponse().getContentAsString()).doesNotContain("refreshToken", next).contains("\"expiresIn\":900");

        MvcResult reuse = mvc.perform(withCsrf(post("/auth/refresh")).cookie(new Cookie("refresh_token", refresh))).andExpect(status().isUnauthorized()).andReturn();
        assertThat(cookieHeader(reuse, "access_token")).contains("Max-Age=0");                  // the browser is told to drop both
        assertThat(cookieHeader(reuse, "refresh_token")).contains("Max-Age=0", "Path=/auth");
        mvc.perform(withCsrf(post("/auth/refresh")).cookie(new Cookie("refresh_token", next))).andExpect(status().isUnauthorized());   // the family is dead
    }

    @Test
    void refreshNeedsCsrfAndTheTokenOnlyCountsFromItsCookie() throws Exception {
        String refresh = valueOf(login(), "refresh_token");

        mvc.perform(post("/auth/refresh").cookie(new Cookie("refresh_token", refresh))).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        // in this mode a token in the body is ignored, so a script that managed to read one elsewhere gains nothing
        mvc.perform(json(withCsrf(post("/auth/refresh")), "{\"refreshToken\":\"" + refresh + "\"}")).andExpect(status().isUnauthorized());
        mvc.perform(withCsrf(post("/auth/refresh"))).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- logout

    @Test
    void logoutNeedsCsrfWorksWithTheRefreshCookieAloneRevokesTheLoginAndDeletesTheCookies() throws Exception {
        String refresh = valueOf(login(), "refresh_token");

        mvc.perform(post("/auth/logout").cookie(new Cookie("refresh_token", refresh))).andExpect(status().isForbidden());
        MvcResult out = mvc.perform(withCsrf(post("/auth/logout")).cookie(new Cookie("refresh_token", refresh))).andExpect(status().isNoContent()).andReturn();   // no access token at all

        assertThat(cookieHeader(out, "access_token")).contains("Max-Age=0", "HttpOnly", "Path=/");
        assertThat(cookieHeader(out, "refresh_token")).contains("Max-Age=0", "HttpOnly", "Path=/auth");
        mvc.perform(withCsrf(post("/auth/refresh")).cookie(new Cookie("refresh_token", refresh))).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForList("select event from auth_audit_log where event = 'LOGOUT'", String.class)).hasSize(1);
    }

    @Test
    void logoutWithNothingOrWithGarbageStillAnswers204AndDeletesTheCookies() throws Exception {
        MvcResult none = mvc.perform(withCsrf(post("/auth/logout"))).andExpect(status().isNoContent()).andReturn();
        MvcResult garbage = mvc.perform(withCsrf(post("/auth/logout")).cookie(new Cookie("refresh_token", "not-a-token"))).andExpect(status().isNoContent()).andReturn();
        for (MvcResult result : List.of(none, garbage)) {
            assertThat(cookieHeader(result, "access_token")).contains("Max-Age=0");
        }
    }

    // ---------------------------------------------------------------- what is not behind CSRF, and the settings

    @Test
    void metasWebhookIsNotBehindCsrfBecauseItProvesItselfWithItsSignature() throws Exception {
        MvcResult result = mvc.perform(json(post("/webhooks/whatsapp"), "{}")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("CSRF_INVALID");       // refused for its signature, not for a missing CSRF token
        assertThat(result.getResponse().getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);
    }

    @Test
    void theSettingsRefuseUnsafeCombinations() {
        var secure = new WebSecurityProperties.Cookie(true, "Lax", "a", "r", "/", "/auth");
        var plain = new WebSecurityProperties.Cookie(false, "None", "a", "r", "/", "/auth");
        assertThatThrownBy(() -> new WebSecurityProperties(new WebSecurityProperties.Csrf(true), false, plain, List.of()))
                .hasMessageContaining("same-site=None needs secure=true");
        assertThatThrownBy(() -> new WebSecurityProperties(new WebSecurityProperties.Csrf(true), false, secure, List.of("https://*.example.com")))
                .hasMessageContaining("exact origins");
        assertThat(new WebSecurityProperties(new WebSecurityProperties.Csrf(true), false, secure, List.of("https://panel.example.com"))).isNotNull();
    }
}
