package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.BusinessHoursEntity;
import java.time.LocalTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BusinessHoursRepository extends JpaRepository<BusinessHoursEntity, Short> {

    List<BusinessHoursEntity> findAllByOrderByWeekdayAsc();

    @Modifying(clearAutomatically = true)
    @Query(value = "insert into business_hours (weekday, opens_at, closes_at) values (:weekday, :opensAt, :closesAt) on conflict do nothing",
            nativeQuery = true)
    int insertIfMissing(@Param("weekday") short weekday, @Param("opensAt") LocalTime opensAt, @Param("closesAt") LocalTime closesAt);
}
