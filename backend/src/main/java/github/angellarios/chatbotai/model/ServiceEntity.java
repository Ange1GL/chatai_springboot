package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/** RN-01..05: a service of the catalog (HAIRCUT, BEARD, COMBO). Disabled, never deleted. */
@Entity
@Table(name = "service")
@Getter
@Setter
@NoArgsConstructor
public class ServiceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "service_id")
    private Long id;

    @Column(name = "code", nullable = false)
    private String code;

    @Column(name = "name", nullable = false)
    private String name;

    /** RN-03: whole currency units (200 means 200 pesos), never a decimal. */
    @Column(name = "price", nullable = false)
    private int price;

    @Column(name = "currency", nullable = false)
    private String currency = "MXN";

    /** RN-01: internal only, never shown to customers. */
    @Column(name = "duration_minutes", nullable = false)
    private short durationMinutes;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
