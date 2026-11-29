package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** RN-26: too many active appointments for this customer. */
public class ActiveLimitReachedException extends BusinessException {

    private final int limit;

    public ActiveLimitReachedException(int limit) {
        super("ACTIVE_LIMIT_REACHED", HttpStatus.CONFLICT, "A customer can have at most " + limit + " active appointments");
        this.limit = limit;
    }

    public int getLimit() {
        return limit;
    }
}
