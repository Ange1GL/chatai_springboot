package github.angellarios.chatbotai.exception;

import org.springframework.http.HttpStatus;

/** RN-23: the slot was taken (database exclusion violation 23P01, or a deadlock between two holds). */
public class SlotTakenException extends BusinessException {

    public SlotTakenException() {
        super("SLOT_TAKEN", HttpStatus.CONFLICT, "That time is no longer available");
    }
}
