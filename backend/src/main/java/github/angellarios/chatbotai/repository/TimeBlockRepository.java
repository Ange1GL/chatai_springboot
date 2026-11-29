package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.TimeBlockEntity;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TimeBlockRepository extends JpaRepository<TimeBlockEntity, Long> {

    /** Blocks that have not ended yet, first page. Ordered by (starts_at, id): a stable keyset. */
    @Query("select b from TimeBlockEntity b where b.endsAt > :now order by b.startsAt, b.id")
    List<TimeBlockEntity> findUpcoming(@Param("now") Instant now, Limit limit);

    /** Blocks that overlap [from, to): for the agenda, ONE query for the whole range. */
    @Query("select b from TimeBlockEntity b where b.startsAt < :to and b.endsAt > :from order by b.startsAt, b.id")
    List<TimeBlockEntity> findOverlapping(@Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select b from TimeBlockEntity b
             where b.endsAt > :now
               and (b.startsAt > :afterStart or (b.startsAt = :afterStart and b.id > :afterId))
             order by b.startsAt, b.id
            """)
    List<TimeBlockEntity> findUpcomingAfter(@Param("now") Instant now, @Param("afterStart") Instant afterStart,
                                            @Param("afterId") Long afterId, Limit limit);
}
