package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.net.InetAddress;
import java.time.Instant;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

/** RN-52: one audited event. Never contains passwords or tokens. */
@Entity
@Table(name = "auth_audit_log")
@Getter
@Setter
@NoArgsConstructor
public class AuthAuditLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "auth_audit_log_id")
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "event", nullable = false)
    private AuthEvent event;

    /** The affected user (null when the email is unknown). */
    @Column(name = "user_id")
    private Long userId;

    /** Who did it, for user management. */
    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "email_attempted")
    private String emailAttempted;

    @JdbcTypeCode(SqlTypes.INET)
    @Column(name = "ip")
    private InetAddress ip;

    @Column(name = "user_agent")
    private String userAgent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details")
    private Map<String, Object> details;

    @Generated(event = EventType.INSERT)
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
