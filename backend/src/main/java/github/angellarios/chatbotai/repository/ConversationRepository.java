package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.ConversationEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<ConversationEntity, Long> {

    Optional<ConversationEntity> findByCustomerId(Long customerId);

    /** One conversation per customer; two first messages together cannot clash. */
    @Modifying(clearAutomatically = true)
    @Query(value = "insert into conversation (customer_id) values (:customerId) on conflict (customer_id) do nothing", nativeQuery = true)
    int insertIfMissing(@Param("customerId") Long customerId);

    /** Data removal on request: back to a blank conversation (the row stays: the AI usage rows point at it). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            update conversation set step = 'IDLE', selected_service_id = null, selected_date = null, active_appointment_id = null,
                                    reschedule_appointment_id = null, failed_attempts = 0
             where customer_id = :customerId
            """, nativeQuery = true)
    int reset(@Param("customerId") Long customerId);
}
