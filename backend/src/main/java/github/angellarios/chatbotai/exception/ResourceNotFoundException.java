package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

public class ResourceNotFoundException extends BusinessException {

    public ResourceNotFoundException(String what) {
        super("NOT_FOUND", HttpStatus.NOT_FOUND, what + " not found");
    }
}
