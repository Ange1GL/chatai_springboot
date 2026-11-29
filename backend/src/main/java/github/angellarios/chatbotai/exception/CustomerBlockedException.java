package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/**
 * RN-43: a blocked number cannot hold or confirm. The message is deliberately generic: it never says why, and
 * never uses the word "blacklist" (RN-42).
 */
public class CustomerBlockedException extends BusinessException {

    public CustomerBlockedException() {
        super("CUSTOMER_BLOCKED", HttpStatus.FORBIDDEN, "This number cannot make bookings");
    }
}
