package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** The caller is logged in but may not do this particular thing (for example disabling themselves). */
public class ForbiddenOperationException extends BusinessException {

    public ForbiddenOperationException(String message) {
        super("FORBIDDEN_OPERATION", HttpStatus.FORBIDDEN, message);
    }
}
