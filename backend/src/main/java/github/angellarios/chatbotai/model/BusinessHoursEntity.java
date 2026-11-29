package github.angellarios.chatbotai.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** RN-14: hours of one weekday, as wall-clock time in the shop time zone. A weekday with no row is a closed day. */
@Entity
@Table(name = "business_hours")
@Getter
@Setter
@NoArgsConstructor
public class BusinessHoursEntity {

    /** 0 = Sunday .. 6 = Saturday. */
    @Id
    @Column(name = "weekday")
    private Short weekday;

    @Column(name = "opens_at", nullable = false)
    private LocalTime opensAt;

    @Column(name = "closes_at", nullable = false)
    private LocalTime closesAt;

    @Column(name = "break_starts_at")
    private LocalTime breakStartsAt;

    @Column(name = "break_ends_at")
    private LocalTime breakEndsAt;
}
