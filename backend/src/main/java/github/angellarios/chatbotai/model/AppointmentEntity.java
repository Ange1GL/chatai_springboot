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

/**
 * An appointment. Every relationship is a pair: the scalar column that is written (customerId) and a
 * read-only object for navigation (customer). The no-overlap rule is a database constraint (V5).
 */
@Entity
@Table(name = "appointment")
@Getter
@Setter
@NoArgsConstructor
public class AppointmentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "appointment_id")
    private Long id;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "customer_id",
            referencedColumnName = "customer_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_appointment_customer")
    )
    private CustomerEntity customer;

    @Column(name = "service_id", nullable = false)
    private Long serviceId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "service_id",
            referencedColumnName = "service_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_appointment_service")
    )
    private ServiceEntity service;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private AppointmentStatus status;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    /** Set while HELD (RN-22). */
    @Column(name = "expires_at")
    private Instant expiresAt;

    /** RN-04: what was agreed, not today's price. */
    @Column(name = "price_snapshot", nullable = false)
    private int priceSnapshot;

    @Column(name = "currency_snapshot", nullable = false)
    private String currencySnapshot = "MXN";

    @Column(name = "duration_minutes_snapshot", nullable = false)
    private short durationMinutesSnapshot;

    @Column(name = "customer_name_snapshot", nullable = false)
    private String customerNameSnapshot;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    /** RN-56: why the shop cancelled or marked a no-show. Internal: never shown to the customer. */
    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_reason")
    private CancellationReason cancelReason;

    /** RN-56: free text with the specific reason. Personal data: erased when the customer is anonymized. */
    @Column(name = "cancel_note")
    private String cancelNote;

    /** RN-36: the appointment this one replaces when the customer reschedules. */
    @Column(name = "replaces_appointment_id")
    private Long replacesAppointmentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "replaces_appointment_id",
            referencedColumnName = "appointment_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_appointment_replaces")
    )
    private AppointmentEntity replacesAppointment;
}
