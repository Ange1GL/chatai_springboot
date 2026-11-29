package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.JobStatus;

/** One row of {@link JobRepository#countByQueueAndStatus}. */
public interface JobCountRow {

    String getQueue();

    JobStatus getStatus();

    long getTotal();
}
