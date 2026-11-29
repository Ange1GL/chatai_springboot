package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.BlockedCustomerEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BlockedCustomerRepository extends JpaRepository<BlockedCustomerEntity, Long> {

    Optional<BlockedCustomerEntity> findByWaNumberAndRemovedAtIsNull(String waNumber);

    Optional<BlockedCustomerEntity> findByIdAndRemovedAtIsNull(Long id);

    /** Active entries, keyset-paged by phone (unique among the active ones). First page. */
    List<BlockedCustomerEntity> findByRemovedAtIsNullOrderByWaNumberAsc(Limit limit);

    List<BlockedCustomerEntity> findByRemovedAtIsNullAndWaNumberGreaterThanOrderByWaNumberAsc(String afterPhone, Limit limit);

    /** Which of these (canonical) numbers are blocked right now: ONE query for a whole page of customers. */
    @Query("select b.waNumber from BlockedCustomerEntity b where b.removedAt is null and b.waNumber in :numbers")
    List<String> findActiveNumbers(@Param("numbers") java.util.Collection<String> numbers);

    /** Marks an active entry as removed: 0 when it does not exist or was already removed. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update BlockedCustomerEntity b set b.removedAt = :now where b.id = :id and b.removedAt is null")
    int markRemoved(@Param("id") Long id, @Param("now") Instant now);

    /**
     * Claims the right to send the blocked notice (RN-44): one atomic UPDATE, so parallel messages from the same
     * number cannot all get a reply. 1 = this caller may send it; 0 = one went out within the hour.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update BlockedCustomerEntity b set b.lastNoticeAt = :now
             where b.id = :id and b.removedAt is null and (b.lastNoticeAt is null or b.lastNoticeAt <= :threshold)
            """)
    int claimNotice(@Param("id") Long id, @Param("now") Instant now, @Param("threshold") Instant threshold);
}
