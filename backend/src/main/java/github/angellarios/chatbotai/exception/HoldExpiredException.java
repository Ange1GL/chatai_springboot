package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** RN-22: the 5-minute hold ran out before the customer confirmed. */
public class HoldExpiredException extends BusinessException {

    public HoldExpiredException() {
        super("HOLD_EXPIRED", HttpStatus.GONE, "The hold expired");
    }
}
