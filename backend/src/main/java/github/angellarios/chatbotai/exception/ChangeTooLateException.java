package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** RN-35: the customer may only cancel or move an appointment up to a number of hours before it. Only the shop can later. */
public class ChangeTooLateException extends BusinessException {

    private final int minHours;

    public ChangeTooLateException(int minHours) {
        super("CHANGE_TOO_LATE", HttpStatus.CONFLICT, "An appointment can only be changed up to " + minHours + " hours before it starts");
        this.minHours = minHours;
    }

    public int getMinHours() {
        return minHours;
    }
}
