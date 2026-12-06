package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.CustomerEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CustomerRepository extends JpaRepository<CustomerEntity, Long> {

    /** The number may be stored in any of its forms (see PhoneNumbers.variants). */
    Optional<CustomerEntity> findFirstByWaNumberIn(Collection<String> waNumbers);

    /**
     * Admin list, keyset-paged by phone (unique). {@code pattern} is a lowercase LIKE pattern with '!' as the escape
     * character ("%" for everyone), matched against the phone and the name. Customers whose data was removed
     * ({@code anonymizedPattern}, see CustomerPrivacyService) are not listed: only their appointment history remains.
     */
    @Query("""
            select c from CustomerEntity c
             where (c.waNumber like :pattern escape '!' or lower(c.name) like :pattern escape '!')
               and c.waNumber not like :anonymizedPattern
             order by c.waNumber
            """)
    List<CustomerEntity> findPage(@Param("pattern") String pattern, @Param("anonymizedPattern") String anonymizedPattern,
                                  org.springframework.data.domain.Limit limit);

    /**
     * For a picker: a few customers whose phone or name contains the pattern (same LIKE pattern as {@link #findPage}), without the
     * ones whose data was removed. One query, no counts.
     */
    @Query("""
            select c.id as id, c.name as name, c.waNumber as waNumber from CustomerEntity c
             where (c.waNumber like :pattern escape '!' or lower(c.name) like :pattern escape '!')
               and c.waNumber not like :anonymizedPattern
             order by lower(c.name), c.waNumber
            """)
    List<CustomerOptionRow> searchOptions(@Param("pattern") String pattern, @Param("anonymizedPattern") String anonymizedPattern,
                                          org.springframework.data.domain.Limit limit);

    @Query("""
            select c from CustomerEntity c
             where c.waNumber > :after and (c.waNumber like :pattern escape '!' or lower(c.name) like :pattern escape '!')
               and c.waNumber not like :anonymizedPattern
             order by c.waNumber
            """)
    List<CustomerEntity> findPageAfter(@Param("pattern") String pattern, @Param("anonymizedPattern") String anonymizedPattern,
                                       @Param("after") String after, org.springframework.data.domain.Limit limit);

    /** Data removal: the customer keeps their row (appointments point at it) but loses name and number. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "update customer set name = :name, wa_number = :placeholder where customer_id = :id", nativeQuery = true)
    int anonymize(@Param("id") Long id, @Param("name") String name, @Param("placeholder") String placeholder);

    /**
     * Retention: customers with no activity since {@code cutoff}: no message, no appointment that ended after it, nothing
     * active, not already anonymized. Oldest first.
     */
    @Query(value = """
            select c.customer_id from customer c
             where c.wa_number not like 'deleted-%'
               and coalesce((select max(v.last_message_at) from conversation v where v.customer_id = c.customer_id), c.created_at) < :cutoff
               and not exists (select 1 from appointment a where a.customer_id = c.customer_id
                                  and (a.ends_at >= :cutoff or a.status in ('HELD', 'CONFIRMED')))
             order by c.customer_id
             limit :limit
            """, nativeQuery = true)
    List<Long> findInactiveIds(@Param("cutoff") java.time.Instant cutoff, @Param("limit") int limit);

    /** Creates the customer only when the number is new: two first messages arriving together cannot clash (RN-07). */
    @Modifying(clearAutomatically = true)
    @Query(value = "insert into customer (wa_number, name) values (:waNumber, :name) on conflict (wa_number) do nothing", nativeQuery = true)
    int insertIfMissing(@Param("waNumber") String waNumber, @Param("name") String name);
}
