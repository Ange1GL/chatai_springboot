package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.config.WhatsAppProperties;
import github.angellarios.chatbotai.exception.WebhookRejectedException;
import github.angellarios.chatbotai.security.WebhookSignatures;
import github.angellarios.chatbotai.service.whatsapp.WebhookPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The two things Meta does: the handshake that saves the webhook URL, and the signed POST for every message. The verify token and
 * the app secret come from {@code WHATSAPP_VERIFY_TOKEN} and {@code WHATSAPP_APP_SECRET}; the app cannot start without them.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final WhatsAppProperties properties;
    private final WhatsAppIngress ingress;
    private final JsonMapper json;

    public WebhookService(WhatsAppProperties properties, WhatsAppIngress ingress, JsonMapper json) {
        this.properties = properties;
        this.ingress = ingress;
        this.json = json;
    }

    /** Meta's one-time check: echo the challenge when the token matches. The verify token is not the app secret. */
    public String verify(String mode, String token, String challenge) {
        if (!"subscribe".equals(mode) || token == null || challenge == null
                || !WebhookSignatures.safeEquals(token, properties.verifyToken())) {
            throw new WebhookRejectedException();
        }
        return challenge;
    }

    /**
     * Verifies the signature over the RAW bytes first, and only then parses. Everything that is not Meta is refused
     * with 403 and never parsed or processed. Answers fast: anything slow was queued. A failure inside makes Meta
     * deliver the message again.
     */
    public void receive(byte[] rawBody, String signatureHeader) {
        if (!WebhookSignatures.isValid(rawBody, signatureHeader, properties.appSecret())) {
            throw new WebhookRejectedException();
        }
        WebhookPayload payload;
        try {
            payload = json.readValue(rawBody, WebhookPayload.class);
        } catch (JacksonException e) {
            log.warn("Signed webhook with a body that is not understood was acknowledged and ignored");
            return; // a payload we cannot read must still be acknowledged, or Meta retries it forever
        }
        ingress.handle(payload);
    }
}
