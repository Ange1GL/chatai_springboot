package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** RN-08: the summary needs a name; the bot asks for it when WhatsApp did not give one. */
public class CustomerNameRequiredException extends BusinessException {

    public CustomerNameRequiredException() {
        super("CUSTOMER_NAME_REQUIRED", HttpStatus.UNPROCESSABLE_ENTITY, "A name is required to book");
    }
}
