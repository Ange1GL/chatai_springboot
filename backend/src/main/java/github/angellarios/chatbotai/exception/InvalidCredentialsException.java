package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** RN-48, RN-50: always the same answer, whatever the reason (unknown email, wrong password, disabled, locked). */
public class InvalidCredentialsException extends BusinessException {

    public InvalidCredentialsException() {
        super("INVALID_CREDENTIALS", HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }
}
