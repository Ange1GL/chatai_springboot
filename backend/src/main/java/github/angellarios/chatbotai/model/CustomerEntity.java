package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/** RN-07: a customer is identified by the WhatsApp number the webhook sends. */
@Entity
@Table(name = "customer")
@Getter
@Setter
@NoArgsConstructor
public class CustomerEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "customer_id")
    private Long id;

    /** As WhatsApp sent it (it is also where replies go). Use PhoneNumbers to compare. */
    @Column(name = "wa_number", nullable = false)
    private String waNumber;

    /** RN-08: from the WhatsApp profile, or typed by the customer. */
    @Column(name = "name")
    private String name;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    /** Read-only navigation (inverse side): to add an appointment, save it with its customerId. */
    @OneToMany(mappedBy = "customer")
    private List<AppointmentEntity> appointments = new ArrayList<>();
}
