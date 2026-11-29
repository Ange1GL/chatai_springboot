package github.angellarios.chatbotai.service.conversation;

import github.angellarios.chatbotai.model.ConversationEntity;
import github.angellarios.chatbotai.model.ConversationStep;

/** RN-32: the state of one conversation, as the state machine sees it. */
public record ConversationState(
        ConversationStep step,
        Long selectedServiceId,
        String selectedDate,
        Long activeAppointmentId,
        Long rescheduleAppointmentId,
        int failedAttempts) {

    public static final ConversationState IDLE = new ConversationState(ConversationStep.IDLE, null, null, null, null, 0);

    public static ConversationState of(ConversationEntity row) {
        return new ConversationState(row.getStep(), row.getSelectedServiceId(), row.getSelectedDate(), row.getActiveAppointmentId(),
                row.getRescheduleAppointmentId(), row.getFailedAttempts());
    }

    /** A clean booking state at {@code step}, keeping nothing from before. */
    public static ConversationState at(ConversationStep step) {
        return new ConversationState(step, null, null, null, null, 0);
    }

    public ConversationState withStep(ConversationStep newStep) {
        return new ConversationState(newStep, selectedServiceId, selectedDate, activeAppointmentId, rescheduleAppointmentId, failedAttempts);
    }

    public ConversationState withFailedAttempts(int attempts) {
        return new ConversationState(step, selectedServiceId, selectedDate, activeAppointmentId, rescheduleAppointmentId, attempts);
    }
}
