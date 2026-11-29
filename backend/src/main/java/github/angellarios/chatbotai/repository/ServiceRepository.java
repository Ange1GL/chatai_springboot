package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.ServiceEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServiceRepository extends JpaRepository<ServiceEntity, Long> {

    Optional<ServiceEntity> findByCodeAndActiveTrue(String code);

    List<ServiceEntity> findByActiveTrueOrderByIdAsc();

    List<ServiceEntity> findAllByOrderByIdAsc();

    boolean existsByCode(String code);

    /** For the seed: creates the service only when its code is missing, never overwrites an edited price. */
    @Modifying(clearAutomatically = true)
    @Query(value = """
            insert into service (code, name, price_cents, currency, duration_minutes)
            values (:code, :name, :priceCents, 'MXN', :durationMinutes)
            on conflict (code) do nothing
            """, nativeQuery = true)
    int insertIfMissing(@Param("code") String code, @Param("name") String name,
                        @Param("priceCents") int priceCents, @Param("durationMinutes") short durationMinutes);
}
