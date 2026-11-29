package github.angellarios.chatbotai.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

/** RN-20: a manual block (vacation, emergency). Instants carry their offset; they are stored as UTC. */
public record CreateTimeBlockRequest(
        @NotNull OffsetDateTime startsAt,
        @NotNull OffsetDateTime endsAt,
        @Size(min = 1, max = 200) String reason) {
}
