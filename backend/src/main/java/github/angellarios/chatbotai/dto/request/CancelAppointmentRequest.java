package github.angellarios.chatbotai.dto.request;

import github.angellarios.chatbotai.model.CancellationReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** RN-56: the shop always says why. The note is optional and internal: the customer never sees either. */
public record CancelAppointmentRequest(
        @NotNull CancellationReason reason,
        @Size(max = 500) String note) {
}
