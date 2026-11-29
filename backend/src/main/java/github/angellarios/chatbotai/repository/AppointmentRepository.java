package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.AppointmentEntity;
import github.angellarios.chatbotai.model.AppointmentStatus;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentRepository extends JpaRepository<AppointmentEntity, Long> {

    /**
     * Everything that overlaps [from, to), with its customer and service in the same query (no N+1).
     * Ordered for the agenda.
     */
    @Query("""
            select a from AppointmentEntity a
              join fetch a.customer
              join fetch a.service
             where a.startsAt < :to and a.endsAt > :from
             order by a.startsAt, a.id
            """)
    List<AppointmentEntity> findInRange(@Param("from") Instant from, @Param("to") Instant to);

    /**
     * Everything that occupies the agenda in [from, to), in ONE query (no per-slot queries):
     * appointments that are CONFIRMED, or HELD and not yet expired (RN-21, RN-22), and manual blocks (RN-20).
     * Cancelled, completed, no-show and expired appointments free the slot.
     */
    @Query(value = """
            select 'APPOINTMENT' as kind, starts_at as "startsAt", ends_at as "endsAt"
              from appointment
             where starts_at < :to and ends_at > :from
               and (status = 'CONFIRMED' or (status = 'HELD' and expires_at > :now))
            union all
            select 'BLOCK', starts_at, ends_at
              from time_block
             where starts_at < :to and ends_at > :from
            """, nativeQuery = true)
    List<BusyRow> findBusy(@Param("from") Instant from, @Param("to") Instant to, @Param("now") Instant now);

    // ------------------------------------------------------------------ locks (call inside a transaction)

    /**
     * Serializes the bookings of one customer until the transaction ends, so two parallel requests cannot
     * both pass the "max active appointments" check (RN-26). The function returns void, hence the cast.
     */
    @Query(value = "select cast(pg_advisory_xact_lock(hashtextextended(cast(:key as text), 0)) as text)", nativeQuery = true)
    String lockCustomer(@Param("key") String key);

    /**
     * One barber, one agenda: new holds are inserted one at a time. The exclusion constraint still decides who
     * wins (RN-23); this lock only keeps parallel INSERTs of partially overlapping ranges from deadlocking
     * each other (Postgres error 40P01), which would reach the customer as a server error instead of "that
     * time is taken". It also makes the buffer rule (RN-19) safe under races.
     */
    @Query(value = "select cast(pg_advisory_xact_lock(hashtextextended('appointments-agenda', 0)) as text)", nativeQuery = true)
    String lockAgenda();

    // ------------------------------------------------------------------ reads

    /**
     * Active = a hold that has not expired, or a confirmed appointment that has not ended (RN-21, RN-26).
     */
    @Query("""
            select count(a) from AppointmentEntity a
             where a.customerId = :customerId
               and ((a.status = github.angellarios.chatbotai.model.AppointmentStatus.HELD and a.expiresAt > :now)
                 or (a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED and a.endsAt > :now))
            """)
    long countActive(@Param("customerId") Long customerId, @Param("now") Instant now);

    /** RN-36: like {@link #countActive} but without the appointment being moved, which does not count against the limit. */
    @Query("""
            select count(a) from AppointmentEntity a
             where a.customerId = :customerId and a.id <> :excludedId
               and ((a.status = github.angellarios.chatbotai.model.AppointmentStatus.HELD and a.expiresAt > :now)
                 or (a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED and a.endsAt > :now))
            """)
    long countActiveExcluding(@Param("customerId") Long customerId, @Param("now") Instant now, @Param("excludedId") Long excludedId);

    /** RN-35: the customer's confirmed appointments that have not ended, soonest first, with the service loaded. */
    @Query("""
            select a from AppointmentEntity a join fetch a.service
             where a.customerId = :customerId
               and a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED and a.endsAt > :now
             order by a.startsAt, a.id
            """)
    List<AppointmentEntity> findUpcomingConfirmed(@Param("customerId") Long customerId, @Param("now") Instant now);

    @Query("""
            select count(a) > 0 from AppointmentEntity a
             where a.customerId = :customerId
               and a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED and a.endsAt > :now
            """)
    boolean hasUpcomingConfirmed(@Param("customerId") Long customerId, @Param("now") Instant now);

    // ------------------------------------------------------------------ guarded updates (each is ONE statement)

    /**
     * An expired hold keeps occupying the exclusion constraint until it is marked EXPIRED, so before inserting
     * we expire any stale hold that overlaps the new range (RN-22).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AppointmentEntity a set a.status = github.angellarios.chatbotai.model.AppointmentStatus.EXPIRED
             where a.status = github.angellarios.chatbotai.model.AppointmentStatus.HELD
               and a.expiresAt <= :now and a.startsAt < :endsAt and a.endsAt > :startsAt
            """)
    int expireStaleHoldsOverlapping(@Param("startsAt") Instant startsAt, @Param("endsAt") Instant endsAt, @Param("now") Instant now);

    /** HELD to CONFIRMED only while the hold has not expired: 0 rows means missing, not held, or expired (RN-22). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AppointmentEntity a
               set a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED, a.confirmedAt = :now, a.expiresAt = null
             where a.id = :id and a.status = github.angellarios.chatbotai.model.AppointmentStatus.HELD and a.expiresAt > :now
            """)
    int confirmHold(@Param("id") Long id, @Param("now") Instant now);

    /** Moves one appointment between statuses in a single guarded UPDATE: 0 rows means it was not in {@code from}. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AppointmentEntity a set a.status = :to where a.id = :id and a.status = :from")
    int transition(@Param("id") Long id, @Param("from") AppointmentStatus from, @Param("to") AppointmentStatus to);

    /** RN-37: CONFIRMED to CANCELLED, freeing the slot at once. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AppointmentEntity a
               set a.status = github.angellarios.chatbotai.model.AppointmentStatus.CANCELLED, a.cancelledAt = :now
             where a.id = :id and a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED
            """)
    int cancelConfirmed(@Param("id") Long id, @Param("now") Instant now);

    /** CONFIRMED to COMPLETED or NO_SHOW, only once the appointment has started. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AppointmentEntity a set a.status = :to
             where a.id = :id and a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED and a.startsAt <= :now
            """)
    int finish(@Param("id") Long id, @Param("to") AppointmentStatus to, @Param("now") Instant now);

    /** Data removal: the name written on past appointments, and the shop's cancellation note (RN-56), are personal data too. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AppointmentEntity a set a.customerNameSnapshot = :name, a.cancelNote = null where a.customerId = :customerId")
    int anonymizeName(@Param("customerId") Long customerId, @Param("name") String name);

    /** Held (not expired) or confirmed and not ended: what stops a customer from being removed. */
    @Query("""
            select count(a) > 0 from AppointmentEntity a
             where a.customerId = :customerId
               and ((a.status = github.angellarios.chatbotai.model.AppointmentStatus.HELD and a.expiresAt > :now)
                 or (a.status = github.angellarios.chatbotai.model.AppointmentStatus.CONFIRMED and a.endsAt > :now))
            """)
    boolean hasActive(@Param("customerId") Long customerId, @Param("now") Instant now);

    // ------------------------------------------------------------------ admin reads (RN-51)

    /** One appointment with its customer and service loaded, for the admin. */
    @Query("select a from AppointmentEntity a join fetch a.customer join fetch a.service where a.id = :id")
    java.util.Optional<AppointmentEntity> findDetailedById(@Param("id") Long id);

    /** The latest appointments of one customer, newest first, with customer and service loaded. */
    @Query("select a from AppointmentEntity a join fetch a.customer join fetch a.service where a.customerId = :customerId order by a.startsAt desc, a.id desc")
    List<AppointmentEntity> findRecentByCustomer(@Param("customerId") Long customerId, org.springframework.data.domain.Limit limit);

    /** Appointments per customer and status for a page of customers: ONE query for the whole page. */
    @Query("select a.customerId as customerId, a.status as status, count(a) as total from AppointmentEntity a where a.customerId in :ids group by a.customerId, a.status")
    List<CustomerStatusCountRow> countByCustomerAndStatus(@Param("ids") java.util.Collection<Long> ids);

    /** The every-minute job: every hold past its expiry becomes EXPIRED (RN-22). Returns how many. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update AppointmentEntity a set a.status = github.angellarios.chatbotai.model.AppointmentStatus.EXPIRED
             where a.status = github.angellarios.chatbotai.model.AppointmentStatus.HELD and a.expiresAt <= :now
            """)
    int expireStaleHolds(@Param("now") Instant now);
}
