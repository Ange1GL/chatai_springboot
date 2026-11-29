package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.JobEntity;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JobRepository extends JpaRepository<JobEntity, Long> {

    /**
     * Claims up to {@code limit} due jobs in ONE statement: the inner SELECT skips rows another worker has locked
     * ({@code FOR UPDATE SKIP LOCKED}), and the UPDATE leases them and counts the attempt. A job whose lease
     * has run out (a crashed worker) is due again. Run inside a transaction.
     */
    @Query(value = """
            update job set locked_until = :leaseUntil, attempts = attempts + 1
             where job_id in (
                   select job_id from job
                    where status = 'PENDING' and run_at <= :now and (locked_until is null or locked_until <= :now)
                    order by run_at, job_id
                    limit :limit
                    for update skip locked)
            returning *
            """, nativeQuery = true)
    List<JobEntity> claimDue(@Param("now") Instant now, @Param("leaseUntil") Instant leaseUntil, @Param("limit") int limit);

    /** Jobs per queue and status (system health). */
    @Query("select j.queue as queue, j.status as status, count(j) as total from JobEntity j group by j.queue, j.status")
    List<JobCountRow> countByQueueAndStatus();

    /** Retention: jobs that failed for good are kept a while for inspection, then purged. Payloads hold phone numbers and text. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from JobEntity j where j.status = github.angellarios.chatbotai.model.JobStatus.FAILED and j.createdAt < :cutoff")
    int deleteFailedOlderThan(@Param("cutoff") Instant cutoff);

    /** A round trip to the database, for the health check. */
    @Query(value = "select 1", nativeQuery = true)
    int ping();

    long countByStatus(github.angellarios.chatbotai.model.JobStatus status);
}
