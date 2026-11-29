package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/** RN-25: idempotency. The WhatsApp message id is the key, so the same webhook delivered twice is processed once. */
@Entity
@Table(name = "processed_message")
@Getter
@Setter
@NoArgsConstructor
public class ProcessedMessageEntity {

    @Id
    @Column(name = "wa_message_id")
    private String waMessageId;

    @Generated(event = EventType.INSERT)
    @Column(name = "received_at", insertable = false, updatable = false)
    private Instant receivedAt;
}
