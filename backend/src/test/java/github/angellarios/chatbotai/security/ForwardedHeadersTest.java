package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;

import github.angellarios.chatbotai.TestcontainersConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * Behind a load balancer the per-IP limit on /auth/* must see the CLIENT's address, but only when the balancer is a trusted
 * proxy: otherwise anyone could send a made-up X-Forwarded-For and dodge the limit. These tests use the same Tomcat settings
 * as the prod profile, over real HTTP (the caller here is 127.0.0.1) with a limit of 2 requests per minute.
 * (The regexes use [.] and [0-9] because a backslash in a .properties value is an escape character and would be eaten.)
 * This class: the caller IS a trusted proxy. {@link ForwardedHeadersUntrustedTest}: it is not.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
@TestPropertySource(properties = {
        "app.auth.auth-requests-per-minute=2",
        "server.forward-headers-strategy=native",
        "server.tomcat.remoteip.remote-ip-header=X-Forwarded-For",
        "server.tomcat.remoteip.internal-proxies=127[.]0[.]0[.]1|10[.][0-9]+[.][0-9]+[.][0-9]+"})
class ForwardedHeadersTest {

    static int post(int port, String forwardedFor) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/auth/login"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}"));
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Value("${local.server.port}")
    int port;

    @Test
    void eachClientBehindTheProxyHasItsOwnLimit() throws Exception {
        for (int client = 1; client <= 4; client++) {
            for (int attempt = 0; attempt < 2; attempt++) {
                assertThat(post(port, "203.0.113." + client)).as("client " + client).isNotEqualTo(429);
            }
        }
        assertThat(post(port, "203.0.113.1")).as("a third attempt of the same client").isEqualTo(429);
    }

    @Test
    void anAddressMadeUpByTheClientDoesNotHelpItDodgeTheLimit() throws Exception {
        // the balancer appends the real client to what the client sent: "<made up>, <real>". The real one is the last that is not a proxy.
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThat(post(port, "198.51.100." + attempt + ", 203.0.113.77")).isNotEqualTo(429);
        }
        assertThat(post(port, "198.51.100.9, 203.0.113.77, 10.0.0.5")).as("the real client is the last address that is not a proxy").isEqualTo(429);
    }
}

/** The caller (127.0.0.1) is NOT in the trusted list: the header is ignored, so it cannot be used to spoof an address. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
@TestPropertySource(properties = {
        "app.auth.auth-requests-per-minute=2",
        "server.forward-headers-strategy=native",
        "server.tomcat.remoteip.remote-ip-header=X-Forwarded-For",
        "server.tomcat.remoteip.internal-proxies=10[.][0-9]+[.][0-9]+[.][0-9]+"})
class ForwardedHeadersUntrustedTest {

    @Value("${local.server.port}")
    int port;

    @Test
    void theHeaderIsIgnoredSoEveryRequestCountsAgainstTheRealPeer() throws Exception {
        assertThat(ForwardedHeadersTest.post(port, "203.0.113.1")).isNotEqualTo(429);
        assertThat(ForwardedHeadersTest.post(port, "203.0.113.2")).isNotEqualTo(429);
        assertThat(ForwardedHeadersTest.post(port, "203.0.113.3")).isEqualTo(429);
    }
}
