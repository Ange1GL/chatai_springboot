package github.angellarios.chatbotai;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import github.angellarios.chatbotai.client.whatsapp.WhatsAppClient;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.security.WebhookSignatures;
import github.angellarios.chatbotai.service.InboundRateLimiter;
import github.angellarios.chatbotai.service.whatsapp.IncomingMessageHandler;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Shared setup for the WhatsApp tests: Meta and the conversation are replaced by mocks. The WhatsApp settings come from the test
 * profile ({@code application-test.yaml}), the same way they come from environment variables in production; the constants below
 * must match that file.
 */
public abstract class WhatsAppTestSupport extends ApiTestSupport {

    public static final String PHONE_NUMBER_ID = "1234567890";
    public static final String ACCESS_TOKEN = "EAAG-test-access-token-0123456789";
    public static final String APP_SECRET = "test-app-secret-0123456789";
    public static final String VERIFY_TOKEN = "test-verify-token-0123456789";

    @MockitoBean
    protected WhatsAppClient whatsApp;
    @MockitoBean
    protected IncomingMessageHandler conversation;

    @Autowired
    protected InboundRateLimiter rateLimiter;

    protected String superadmin;

    @BeforeEach
    void setUpWhatsApp() throws Exception {
        resetShop();
        jdbc.execute("truncate table processed_message, job, blocked_customer restart identity cascade");
        rateLimiter.reset();
        createUser(UserRole.SUPERADMIN, "boss@example.com");
        superadmin = bearer(login("boss@example.com").accessToken());
    }

    /** One webhook with the given messages, for the configured number, with a profile name for 5215512345678. */
    protected static String webhook(String... messages) {
        return """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{"field":"messages","value":{
                  "messaging_product":"whatsapp","metadata":{"display_phone_number":"15550001111","phone_number_id":"%s"},
                  "contacts":[{"profile":{"name":"Ana López"},"wa_id":"5215512345678"}],
                  "messages":[%s]}}]}]}
                """.formatted(PHONE_NUMBER_ID, String.join(",", messages));
    }

    protected static String text(String id, String from, String body) {
        return "{\"id\":\"" + id + "\",\"from\":\"" + from + "\",\"timestamp\":\"1795867200\",\"type\":\"text\",\"text\":{\"body\":\"" + body + "\"}}";
    }

    /** Sends the body to the webhook signed with the app secret, like Meta does. */
    protected MvcResult deliver(String body) throws Exception {
        return deliver(body, WebhookSignatures.compute(body.getBytes(StandardCharsets.UTF_8), APP_SECRET));
    }

    protected MvcResult deliver(String body, String signature) throws Exception {
        var request = post("/webhooks/whatsapp").contentType(MediaType.APPLICATION_JSON).content(body.getBytes(StandardCharsets.UTF_8));
        if (signature != null) {
            request = request.header("X-Hub-Signature-256", signature);
        }
        return mvc.perform(request).andReturn();
    }
}
