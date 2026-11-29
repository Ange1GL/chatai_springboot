package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.BlacklistAuditLogEntity;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BlacklistAuditLogRepository extends JpaRepository<BlacklistAuditLogEntity, Long> {

    /** Newest first, keyset on (created_at, id). {@code action} "" means any. */
    @Query(value = """
            select * from blacklist_audit_log
             where (:action = '' or action = :action)
               and (created_at < :afterAt or (created_at = :afterAt and blacklist_audit_log_id < :afterId))
             order by created_at desc, blacklist_audit_log_id desc
             limit :limit
            """, nativeQuery = true)
    List<BlacklistAuditLogEntity> page(@Param("action") String action, @Param("afterAt") Instant afterAt, @Param("afterId") long afterId, @Param("limit") int limit);
}
