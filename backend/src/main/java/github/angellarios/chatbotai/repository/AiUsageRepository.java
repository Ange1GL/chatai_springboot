package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.AiUsageEntity;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AiUsageRepository extends JpaRepository<AiUsageEntity, Long> {

    /** Tokens (input + output) spent since {@code since}; 0 when nothing was used. */
    @Query("select coalesce(sum(u.inputTokens + u.outputTokens), 0) from AiUsageEntity u where u.createdAt >= :since")
    long tokensSince(@Param("since") Instant since);

    /** Tokens and calls per shop-local day and model since {@code since}, newest day first. */
    @Query(value = """
            select to_char(created_at at time zone cast(:zone as text), 'YYYY-MM-DD') as day, model as model,
                   sum(input_tokens) as inputTokens, sum(output_tokens) as outputTokens, count(*) as calls
              from ai_usage
             where created_at >= :since
             group by 1, 2
             order by 1 desc, 2
            """, nativeQuery = true)
    java.util.List<AiUsageDayRow> perDayAndModel(@Param("since") Instant since, @Param("zone") String zone);
}
