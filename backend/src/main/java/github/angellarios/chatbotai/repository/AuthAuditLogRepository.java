package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.AuthAuditLogEntity;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthAuditLogRepository extends JpaRepository<AuthAuditLogEntity, Long> {

    /**
     * Newest first, keyset on (created_at, id). {@code event} "" and {@code userId} -1 mean "any". {@code Instant} keeps the
     * microseconds Postgres stores, so rows that share a millisecond are neither skipped nor repeated.
     */
    @Query(value = """
            select * from auth_audit_log
             where (:event = '' or event = :event) and (:userId < 0 or user_id = :userId)
               and (created_at < :afterAt or (created_at = :afterAt and auth_audit_log_id < :afterId))
             order by created_at desc, auth_audit_log_id desc
             limit :limit
            """, nativeQuery = true)
    List<AuthAuditLogEntity> page(@Param("event") String event, @Param("userId") long userId, @Param("afterAt") Instant afterAt,
                                  @Param("afterId") long afterId, @Param("limit") int limit);

    /** Retention: login records hold IPs and user agents. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AuthAuditLogEntity a where a.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);
}
