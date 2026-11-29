package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * RN-38..RN-45: a blocked WhatsApp number, decided only by the admin. A removed block stays as history
 * ({@code removedAt}); only one active block per number exists (a unique index in V6).
 */
@Entity
@Table(name = "blocked_customer")
@Getter
@Setter
@NoArgsConstructor
public class BlockedCustomerEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "blocked_customer_id")
    private Long id;

    /** Canonical form (digits only, Mexican mobile folded into 52 + 10 digits): see PhoneNumbers. */
    @Column(name = "wa_number", nullable = false)
    private String waNumber;

    @Column(name = "name")
    private String name;

    /** Internal. Never shown to the customer (RN-39). */
    @Column(name = "reason", nullable = false)
    private String reason;

    /** Set when the number already belongs to a customer. */
    @Column(name = "customer_id")
    private Long customerId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "customer_id",
            referencedColumnName = "customer_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_blocked_customer_customer")
    )
    private CustomerEntity customer;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "removed_at")
    private Instant removedAt;

    /** RN-44: when the fixed message was last sent to this number. */
    @Column(name = "last_notice_at")
    private Instant lastNoticeAt;
}
