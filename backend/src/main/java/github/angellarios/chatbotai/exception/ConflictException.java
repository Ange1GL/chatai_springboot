package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** The request is valid but clashes with the current state (duplicate email, last superadmin...). */
public class ConflictException extends BusinessException {

    public ConflictException(String code, String message) {
        super(code, HttpStatus.CONFLICT, message);
    }
}
