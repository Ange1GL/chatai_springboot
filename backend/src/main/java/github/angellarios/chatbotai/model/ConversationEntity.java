package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/** RN-32: the state machine lives in the database, one row per customer. */
@Entity
@Table(name = "conversation")
@Getter
@Setter
@NoArgsConstructor
public class ConversationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "conversation_id")
    private Long id;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "customer_id",
            referencedColumnName = "customer_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_conversation_customer")
    )
    private CustomerEntity customer;

    @Enumerated(EnumType.STRING)
    @Column(name = "step", nullable = false)
    private ConversationStep step = ConversationStep.IDLE;

    @Column(name = "selected_service_id")
    private Long selectedServiceId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "selected_service_id",
            referencedColumnName = "service_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_conversation_service")
    )
    private ServiceEntity selectedService;

    /** YYYY-MM-DD in the shop time zone. */
    @Column(name = "selected_date")
    private String selectedDate;

    /** The current HELD appointment, if any. No foreign key (avoids a cycle with appointment): the service enforces it. */
    @Column(name = "active_appointment_id")
    private Long activeAppointmentId;

    /** RN-36: the confirmed appointment being moved to a new time (a later phase). */
    @Column(name = "reschedule_appointment_id")
    private Long rescheduleAppointmentId;

    /** RN-12: consecutive messages that could not be understood. */
    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
