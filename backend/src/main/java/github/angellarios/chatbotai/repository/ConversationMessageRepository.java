package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.ConversationMessageEntity;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationMessageRepository extends JpaRepository<ConversationMessageEntity, Long> {

    /** The latest messages, newest first (the caller reverses them). */
    List<ConversationMessageEntity> findByConversationIdOrderByCreatedAtDescIdDesc(Long conversationId, Limit limit);

    /** Retention: the history only has to cover the last messages the AI sees, plus a short time for support. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ConversationMessageEntity m where m.createdAt < :cutoff")
    int deleteOlderThan(@Param("cutoff") Instant cutoff);

    /** Data removal on request: every message of one customer's conversation. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "delete from conversation_message where conversation_id in (select conversation_id from conversation where customer_id = :customerId)", nativeQuery = true)
    int deleteAllOfCustomer(@Param("customerId") Long customerId);
}
