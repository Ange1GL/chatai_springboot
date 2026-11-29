package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** The webhook was not called by Meta (bad or missing signature, wrong verify token): refused with no detail. */
public class WebhookRejectedException extends BusinessException {

    public WebhookRejectedException() {
        super("WEBHOOK_REJECTED", HttpStatus.FORBIDDEN, "Forbidden");
    }
}
