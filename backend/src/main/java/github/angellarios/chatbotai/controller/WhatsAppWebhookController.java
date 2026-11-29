package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.exception.WebhookRejectedException;
import github.angellarios.chatbotai.service.WebhookService;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The webhook Meta calls. It is public (no login) and not rate-limited by IP: Meta calls from many addresses in
 * bursts; the signature and the per-number limit protect it instead (RN-54).
 *
 * <p>The logs only say THAT the endpoint ran and how it ended: never the verify token, the signature, the body, a phone number or
 * a message text.
 */
@Slf4j
@RestController
@RequestMapping("/webhooks/whatsapp")
public class WhatsAppWebhookController {

    private final WebhookService webhook;

    public WhatsAppWebhookController(WebhookService webhook) {
        this.webhook = webhook;
    }

    /** Meta's one-time check when the webhook URL is saved. */
    @GetMapping(produces = MediaType.TEXT_PLAIN_VALUE)
    public String verify(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        log.info("Webhook GET received (Meta's handshake): mode={}, token sent={}, challenge sent={}", mode, token != null, challenge != null);
        try {
            String answer = webhook.verify(mode, token, challenge);
            log.info("Webhook GET accepted: the verify token matches");
            return answer;
        } catch (WebhookRejectedException e) {
            log.warn("Webhook GET rejected: wrong mode or verify token (check WHATSAPP_VERIFY_TOKEN against Meta's panel)");
            throw e;
        }
    }

    /** The body is read as raw bytes: the signature is computed over exactly what Meta sent. */
    @PostMapping
    public Map<String, String> receive(@RequestBody(required = false) byte[] rawBody,
                                       @RequestHeader(name = "X-Hub-Signature-256", required = false) String signature) {
        byte[] body = rawBody == null ? new byte[0] : rawBody;
        log.info("Webhook POST received: {} bytes, signature header sent={}", body.length, signature != null);
        try {
            webhook.receive(body, signature);
            log.info("Webhook POST accepted and handed over");
            return Map.of("status", "ok");
        } catch (WebhookRejectedException e) {
            log.warn("Webhook POST rejected: the signature does not match (check WHATSAPP_APP_SECRET against Meta's App settings)");
            throw e;
        }
    }
}
