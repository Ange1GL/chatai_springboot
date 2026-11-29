package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** The requested start is not a bookable time at all (outside hours, off the grid, in the break, too soon, too far). */
public class SlotNotAvailableException extends BusinessException {

    public SlotNotAvailableException() {
        super("SLOT_NOT_AVAILABLE", HttpStatus.UNPROCESSABLE_ENTITY, "That is not a bookable time");
    }
}
