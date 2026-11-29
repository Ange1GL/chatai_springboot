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
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

/** RN-45: who added or removed a blocked number, and when. */
@Entity
@Table(name = "blacklist_audit_log")
@Getter
@Setter
@NoArgsConstructor
public class BlacklistAuditLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "blacklist_audit_log_id")
    private Long id;

    @Column(name = "blocked_customer_id", nullable = false)
    private Long blockedCustomerId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "blocked_customer_id",
            referencedColumnName = "blocked_customer_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_blacklist_audit_log_blocked")
    )
    private BlockedCustomerEntity blockedCustomer;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false)
    private BlacklistAction action;

    @Column(name = "actor_user_id", nullable = false)
    private Long actorUserId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "actor_user_id",
            referencedColumnName = "user_id",
            updatable = false,
            insertable = false,
            foreignKey = @ForeignKey(name = "fk_blacklist_audit_log_actor")
    )
    private UserEntity actor;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details")
    private Map<String, Object> details;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
