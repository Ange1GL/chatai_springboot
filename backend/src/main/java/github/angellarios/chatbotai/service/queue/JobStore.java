package github.angellarios.chatbotai.service.queue;

import github.angellarios.chatbotai.model.JobEntity;
import github.angellarios.chatbotai.model.JobStatus;
import github.angellarios.chatbotai.repository.JobRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The database side of the queue: each method is one short transaction, and none of them runs a handler. */
@Service
public class JobStore {

    private static final int MAX_ERROR_CHARS = 500;

    private final JobRepository jobs;

    public JobStore(JobRepository jobs) {
        this.jobs = jobs;
    }

    @Transactional
    public JobEntity add(String queue, Map<String, Object> payload, int maxAttempts, Instant now) {
        JobEntity job = new JobEntity();
        job.setQueue(queue);
        job.setPayload(payload);
        job.setMaxAttempts(maxAttempts);
        job.setRunAt(now);
        return jobs.saveAndFlush(job);
    }

    /** Claims due jobs for {@code lease}; the attempt is counted now, so a worker that crashes still spends one. */
    @Transactional
    public List<JobEntity> claimDue(Instant now, Duration lease, int limit) {
        return jobs.claimDue(now, now.plus(lease), limit);
    }

    /** Success: the job is gone. */
    @Transactional
    public void complete(Long jobId) {
        jobs.deleteById(jobId);
    }

    /** Failure: retry later with a doubling delay, or keep it as FAILED once the attempts are spent. */
    @Transactional
    public void fail(Long jobId, String error, Instant now, Duration retryBase) {
        jobs.findById(jobId).ifPresent(job -> {
            job.setLastError(error == null ? null : error.substring(0, Math.min(error.length(), MAX_ERROR_CHARS)));
            job.setLockedUntil(null);
            if (job.getAttempts() >= job.getMaxAttempts()) {
                job.setStatus(JobStatus.FAILED);
            } else {
                job.setRunAt(now.plus(retryBase.multipliedBy(1L << Math.max(0, job.getAttempts() - 1))));
            }
            jobs.save(job);
        });
    }
}
