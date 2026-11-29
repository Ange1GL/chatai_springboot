package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.ProcessedMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessageEntity, String> {

    /** 1 when the id is new, 0 when it was already there: two simultaneous deliveries cannot both win (RN-25). */
    @Modifying(clearAutomatically = true)
    @Query(value = "insert into processed_message (wa_message_id) values (:id) on conflict do nothing", nativeQuery = true)
    int insertIfNew(@Param("id") String id);

    /** Retention: Meta only redelivers within a short window, so old ids are no longer needed. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ProcessedMessageEntity p where p.receivedAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") java.time.Instant cutoff);
}
