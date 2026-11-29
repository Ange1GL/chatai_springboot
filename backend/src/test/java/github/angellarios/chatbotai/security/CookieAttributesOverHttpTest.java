package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;

import github.angellarios.chatbotai.TestcontainersConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * The cookie attributes as a real browser would receive them, from a real Tomcat: MockMvc does not print every attribute (SameSite),
 * and the attributes are the whole security of these cookies.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
@TestPropertySource(properties = {
        "app.web-security.csrf.enabled=true",
        "app.web-security.tokens-in-body=false",
        "app.web-security.cookie.secure=true",
        "app.web-security.cookie.same-site=Strict"})
class CookieAttributesOverHttpTest {

    @Value("${local.server.port}")
    int port;
    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String cookie(HttpResponse<?> response, String name) {
        return response.headers().allValues("Set-Cookie").stream().filter(h -> h.startsWith(name + "=")).findFirst().orElse(null);
    }

    @Test
    void theCsrfCookieAndTheAuthCookiesCarryTheConfiguredAttributes() throws Exception {
        HttpResponse<String> csrf = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/csrf")));
        assertThat(csrf.statusCode()).isEqualTo(204);
        String xsrf = cookie(csrf, "XSRF-TOKEN");
        assertThat(xsrf).isNotNull().contains("Secure", "SameSite=Strict", "Path=/").doesNotContain("HttpOnly");

        // without the CSRF header nothing happens, and no auth cookie is set
        HttpResponse<String> refused = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/login"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")));
        assertThat(refused.statusCode()).as("no CSRF header: refused before anything else").isEqualTo(403);
        assertThat(refused.headers().allValues("Set-Cookie")).noneMatch(h -> h.startsWith("access_token=") || h.startsWith("refresh_token="));

        List<String> logout = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/logout"))
                .header("Cookie", "XSRF-TOKEN=abc").header("X-XSRF-TOKEN", "abc").POST(HttpRequest.BodyPublishers.noBody())).headers().allValues("Set-Cookie");
        String expiredAccess = logout.stream().filter(h -> h.startsWith("access_token=")).findFirst().orElseThrow();
        String expiredRefresh = logout.stream().filter(h -> h.startsWith("refresh_token=")).findFirst().orElseThrow();
        assertThat(expiredAccess).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/", "Max-Age=0");
        assertThat(expiredRefresh).contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/auth", "Max-Age=0");
    }
}
