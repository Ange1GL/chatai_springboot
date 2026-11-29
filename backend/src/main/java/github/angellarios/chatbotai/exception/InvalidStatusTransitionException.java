package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** RN-21, RN-22: the status machine does not allow this move. */
public class InvalidStatusTransitionException extends BusinessException {

    public InvalidStatusTransitionException(String from, String to) {
        super("INVALID_STATUS_TRANSITION", HttpStatus.CONFLICT, "An appointment cannot go from " + from + " to " + to);
    }
}
