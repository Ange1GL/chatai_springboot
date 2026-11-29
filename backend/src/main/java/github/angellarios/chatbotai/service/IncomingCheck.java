package github.angellarios.chatbotai.service;

/** The answer for an incoming WhatsApp message (RN-41, RN-44). */
public sealed interface IncomingCheck {

    /** Not blocked: carry on with the conversation. */
    record NotBlocked() implements IncomingCheck {
    }

    /** Blocked: no AI, no catalog. Send {@code message} (RN-42) as the only reply. */
    record BlockedReply(String message) implements IncomingCheck {
    }

    /** Blocked, and the notice already went out within the hour: stay silent (RN-44). */
    record BlockedSilent() implements IncomingCheck {
    }
}
