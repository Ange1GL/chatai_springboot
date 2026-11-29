package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** The request parses but breaks a rule that needs more than the request itself to check. */
public class BadRequestException extends BusinessException {

    public BadRequestException(String code, String message) {
        super(code, HttpStatus.BAD_REQUEST, message);
    }
}
