package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

/** The single shop row (id = 1): profile and configuration. The database makes a second row impossible. */
@Entity
@Table(name = "shop_settings")
@Getter
@Setter
@NoArgsConstructor
public class ShopSettingsEntity {

    public static final short SINGLETON_ID = 1;

    @Id
    @Column(name = "shop_settings_id")
    private Short id = SINGLETON_ID;

    @Column(name = "name", nullable = false)
    private String name;

    /** RN-14: IANA zone in which opening hours are read. */
    @Column(name = "time_zone", nullable = false)
    private String timeZone = "America/Mexico_City";

    @Column(name = "slot_grid_minutes", nullable = false)
    private short slotGridMinutes = 15;

    @Column(name = "min_lead_minutes", nullable = false)
    private int minLeadMinutes = 60;

    @Column(name = "max_window_days", nullable = false)
    private short maxWindowDays = 30;

    @Column(name = "buffer_minutes", nullable = false)
    private short bufferMinutes;

    @Column(name = "hold_minutes", nullable = false)
    private short holdMinutes = 5;

    @Column(name = "max_active_appointments", nullable = false)
    private short maxActiveAppointments = 2;

    @Column(name = "cancellation_min_hours", nullable = false)
    private short cancellationMinHours = 2;

    @Column(name = "blocked_message", nullable = false)
    private String blockedMessage;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
