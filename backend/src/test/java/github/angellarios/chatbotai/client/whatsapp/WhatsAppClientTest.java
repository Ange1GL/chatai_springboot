package github.angellarios.chatbotai.client.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import github.angellarios.chatbotai.config.WhatsAppCloudProperties;
import github.angellarios.chatbotai.config.WhatsAppProperties;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The client against a local stand-in for Meta: it checks what is sent, never calls the real API. */
class WhatsAppClientTest {

    record Call(String method, String path, String authorization, String contentType, String body) {
    }

    static final String TOKEN = "EAAG-this-is-a-secret-access-token";

    HttpServer server;
    final List<Call> calls = new CopyOnWriteArrayList<>();
    volatile int responseStatus = 200;
    volatile String responseBody = "{\"messages\":[{\"id\":\"wamid.out\"}]}";
    String base;
    WhatsAppClient client;
    final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.add(new Call(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Type"), body));
            byte[] out = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";   // a trailing slash must not break the URL
        client = clientWith(TOKEN, "1234567890");
    }

    /** A client configured the way the environment variables would configure it. */
    WhatsAppClient clientWith(String systemUserToken, String phoneNumberId) {
        return new WhatsAppClient(new WhatsAppCloudProperties(systemUserToken, phoneNumberId, "v26.0", base, Duration.ofSeconds(5), Duration.ofSeconds(10)), json);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private tools.jackson.databind.JsonNode lastBody() {
        return json.readTree(calls.getLast().body());
    }

    @Test
    void sendsATextToTheRightUrlWithTheBearerToken() {
        client.sendText("5215512345678", "Hola Ana");
        Call call = calls.getFirst();
        assertThat(call.method()).isEqualTo("POST");
        assertThat(call.path()).isEqualTo("/v26.0/1234567890/messages");
        assertThat(call.authorization()).isEqualTo("Bearer " + TOKEN);
        assertThat(call.contentType()).startsWith("application/json");
        var body = lastBody();
        assertThat(body.get("messaging_product").asString()).isEqualTo("whatsapp");
        assertThat(body.get("to").asString()).isEqualTo("5215512345678");
        assertThat(body.get("type").asString()).isEqualTo("text");
        assertThat(body.get("text").get("body").asString()).isEqualTo("Hola Ana");
        assertThat(body.get("text").get("preview_url").asBoolean()).isFalse();
    }

    @Test
    void sendsReplyButtons() {
        client.sendButtons("5215512345678", "¿Confirmas?", List.of(new ReplyButton("confirm", "Confirmar"), new ReplyButton("change", "Cambiar")));
        var interactive = lastBody().get("interactive");
        assertThat(lastBody().get("type").asString()).isEqualTo("interactive");
        assertThat(interactive.get("type").asString()).isEqualTo("button");
        assertThat(interactive.get("body").get("text").asString()).isEqualTo("¿Confirmas?");
        var buttons = interactive.get("action").get("buttons");
        assertThat(buttons).hasSize(2);
        assertThat(buttons.get(0).get("type").asString()).isEqualTo("reply");
        assertThat(buttons.get(0).get("reply").get("id").asString()).isEqualTo("confirm");
        assertThat(buttons.get(0).get("reply").get("title").asString()).isEqualTo("Confirmar");
    }

    @Test
    void sendsAListAndLeavesOutAnAbsentDescription() {
        client.sendList("5215512345678", "Elige", "Ver horarios", List.of(new ListRow("s1", "10:00"), new ListRow("s2", "10:15", "Corte")));
        var action = lastBody().get("interactive").get("action");
        assertThat(lastBody().get("interactive").get("type").asString()).isEqualTo("list");
        assertThat(action.get("button").asString()).isEqualTo("Ver horarios");
        var rows = action.get("sections").get(0).get("rows");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).has("description")).isFalse();
        assertThat(rows.get(1).get("description").asString()).isEqualTo("Corte");
    }

    @Test
    void refusesMessagesThatBreakTheCloudApiLimitsBeforeSendingAnything() {
        assertThatThrownBy(() -> client.sendText("5215512345678", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendText("5215512345678", "x".repeat(1025))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendButtons("5215512345678", "x", List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendButtons("5215512345678", "x", List.of(new ReplyButton("1", "a"), new ReplyButton("2", "b"),
                new ReplyButton("3", "c"), new ReplyButton("4", "d")))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendButtons("5215512345678", "x", List.of(new ReplyButton("1", "t".repeat(21))))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendList("5215512345678", "x", "b".repeat(21), List.of(new ListRow("1", "a")))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendList("5215512345678", "x", "ok", List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendList("5215512345678", "x", "ok", java.util.stream.IntStream.range(0, 11).mapToObj(i -> new ListRow("r" + i, "t")).toList()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendList("5215512345678", "x", "ok", List.of(new ListRow("1", "t".repeat(25))))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.sendList("5215512345678", "x", "ok", List.of(new ListRow("1", "t", "d".repeat(73))))).isInstanceOf(IllegalArgumentException.class);
        assertThat(calls).isEmpty();
    }

    @Test
    void acceptsExactlyTheLimits() {
        client.sendText("5215512345678", "x".repeat(1024));
        client.sendButtons("5215512345678", "x", List.of(new ReplyButton("1", "t".repeat(20)), new ReplyButton("2", "b"), new ReplyButton("3", "c")));
        client.sendList("5215512345678", "x", "b".repeat(20), java.util.stream.IntStream.range(0, 10).mapToObj(i -> new ListRow("r" + i, "t".repeat(24), "d".repeat(72))).toList());
        assertThat(calls).hasSize(3);
    }

    @Test
    void anApiErrorKeepsMetasReasonButNeverTheAccessToken() {
        responseStatus = 400;
        responseBody = "{\"error\":{\"message\":\"Recipient phone number not in allowed list\",\"code\":131030}}";
        assertThatThrownBy(() -> client.sendText("5215512345678", "hola"))
                .isInstanceOfSatisfying(WhatsAppApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getMessage()).contains("Recipient phone number not in allowed list", "131030").doesNotContain(TOKEN).doesNotContain("5215512345678");
                });
    }

    @Test
    void anErrorWithoutAReadableBodyStillFailsCleanly() {
        responseStatus = 502;
        responseBody = "<html>Bad gateway</html>";
        assertThatThrownBy(() -> client.sendText("5215512345678", "hola")).isInstanceOfSatisfying(WhatsAppApiException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(502);
            assertThat(e.getMessage()).contains("no detail");
        });
    }

    @Test
    void withoutTheTokenOrTheNumberNothingIsSent() {
        assertThatThrownBy(() -> clientWith("", "1234567890").sendText("5215512345678", "hola")).isInstanceOf(WhatsAppNotConfiguredException.class);
        assertThatThrownBy(() -> clientWith(TOKEN, "").sendText("5215512345678", "hola")).isInstanceOf(WhatsAppNotConfiguredException.class);
        assertThat(calls).isEmpty();
    }

    @Test
    void theSettingsToStringNeverShowsTheSecrets() {
        var webhook = new WhatsAppProperties("verify-token-16-chars", "app-secret-16-chars");
        var cloud = new WhatsAppCloudProperties(TOKEN, "1234567890", "v26.0", base, Duration.ofSeconds(5), Duration.ofSeconds(10));
        String shown = webhook + " " + cloud;
        assertThat(shown).contains("1234567890").doesNotContain(TOKEN).doesNotContain("app-secret-16-chars").doesNotContain("verify-token-16-chars");
    }
}
