package github.angellarios.chatbotai.client.whatsapp;

import github.angellarios.chatbotai.config.WhatsAppCloudProperties;
import github.angellarios.chatbotai.util.PhoneNumbers;
import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends messages through the Cloud API with Spring's {@code RestClient} (no heavy SDK). It is the only class that
 * talks to Meta, so everything else is tested with a fake. Never call it inside a database transaction.
 */
@Component
public class WhatsAppClient {

    /** WhatsApp Cloud API limits (checked here so a bad message fails before it is sent). */
    public static final int BODY_CHARS = 1024;
    public static final int MAX_BUTTONS = 3;
    public static final int BUTTON_TITLE_CHARS = 20;
    public static final int MAX_ROWS = 10;
    public static final int ROW_TITLE_CHARS = 24;
    public static final int ROW_DESCRIPTION_CHARS = 72;
    public static final int LIST_BUTTON_CHARS = 20;

    private static final Logger log = LoggerFactory.getLogger(WhatsAppClient.class);

    private record ApiError(Error error) {
        record Error(String message, Integer code) {
        }
    }

    private final WhatsAppCloudProperties properties;
    private final JsonMapper json;
    private final RestClient rest;

    public WhatsAppClient(WhatsAppCloudProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build());
        factory.setReadTimeout(properties.readTimeout());
        this.rest = RestClient.builder().requestFactory(factory).build();
    }

    public void sendText(String to, String body) {
        assertLength("body", body, BODY_CHARS);
        post(to, Map.of("type", "text", "text", Map.of("body", body, "preview_url", false)));
    }

    /** Up to 3 reply buttons (RN-13). The customer's tap comes back as a {@code button} message with the button id. */
    public void sendButtons(String to, String body, List<ReplyButton> buttons) {
        assertLength("body", body, BODY_CHARS);
        if (buttons.isEmpty() || buttons.size() > MAX_BUTTONS) {
            throw new IllegalArgumentException("A message takes 1 to " + MAX_BUTTONS + " buttons");
        }
        buttons.forEach(b -> assertLength("button title", b.title(), BUTTON_TITLE_CHARS));
        post(to, Map.of("type", "interactive", "interactive", Map.of(
                "type", "button",
                "body", Map.of("text", body),
                "action", Map.of("buttons", buttons.stream().map(b -> Map.of("type", "reply", "reply", Map.of("id", b.id(), "title", b.title()))).toList()))));
    }

    /** A list with up to 10 rows (RN-13). The tap comes back as a {@code list} message with the row id. */
    public void sendList(String to, String body, String buttonLabel, List<ListRow> rows) {
        assertLength("body", body, BODY_CHARS);
        assertLength("list button", buttonLabel, LIST_BUTTON_CHARS);
        if (rows.isEmpty() || rows.size() > MAX_ROWS) {
            throw new IllegalArgumentException("A list takes 1 to " + MAX_ROWS + " rows");
        }
        for (ListRow row : rows) {
            assertLength("row title", row.title(), ROW_TITLE_CHARS);
            if (row.description() != null) {
                assertLength("row description", row.description(), ROW_DESCRIPTION_CHARS);
            }
        }
        post(to, Map.of("type", "interactive", "interactive", Map.of(
                "type", "list",
                "body", Map.of("text", body),
                "action", Map.of("button", buttonLabel, "sections", List.of(Map.of("rows", rows))))));
    }

    private void post(String to, Map<String, Object> message) {
        if (!properties.senderEnabled()) {
            throw new WhatsAppNotConfiguredException();      // SYSTEM_USER_EMPLOYEE_META or WHATSAPP_PHONE_NUMBER_ID is not set
        }
        String base = properties.baseUrl().replaceAll("/+$", "");
        String url = base + "/" + properties.apiVersion() + "/" + properties.phoneNumberId() + "/messages";

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("messaging_product", "whatsapp");
        body.put("recipient_type", "individual");
        body.put("to", to);
        body.putAll(message);
        try {
            rest.post().uri(url)
                    .header("Authorization", "Bearer " + properties.systemUserToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            log.info("WhatsApp reply sent to {}", PhoneNumbers.mask(to));
        } catch (RestClientResponseException e) {
            log.warn("WhatsApp send failed: status {} to {}", e.getStatusCode().value(), PhoneNumbers.mask(to));
            throw new WhatsAppApiException(e.getStatusCode().value(), readDetail(e.getResponseBodyAsString()));
        }
    }

    /** Meta answers {@code {"error":{"message":..,"code":..}}}. Only that is kept: never the request. */
    private String readDetail(String responseBody) {
        try {
            ApiError parsed = json.readValue(responseBody, ApiError.class);
            if (parsed.error() == null || parsed.error().message() == null) {
                return "no detail";
            }
            return parsed.error().message() + (parsed.error().code() != null ? " (code " + parsed.error().code() + ")" : "");
        } catch (RuntimeException e) {
            return "no detail";
        }
    }

    private static void assertLength(String field, String value, int max) {
        if (value == null || value.isEmpty() || value.length() > max) {
            throw new IllegalArgumentException("The " + field + " must have 1 to " + max + " characters");
        }
    }
}
