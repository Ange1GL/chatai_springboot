-- A small durable queue on PostgreSQL (no Redis): the webhook stores the work and answers 200 at once; a worker
-- picks it up with SELECT ... FOR UPDATE SKIP LOCKED, so several instances never run the same job twice.
--  * a job that succeeds is deleted;
--  * a job that fails is retried with a growing delay until max_attempts, then kept as FAILED for inspection;
--  * a worker that crashes mid-job loses its lease (locked_until) and the job is picked up again.
create table job (
    job_id       bigint      generated always as identity,
    queue        text        not null,
    payload      jsonb       not null,
    status       text        not null default 'PENDING',
    attempts     integer     not null default 0,       -- counted when the job is claimed, so a crash counts too
    max_attempts integer     not null default 4,
    run_at       timestamptz not null default now(),
    locked_until timestamptz,
    last_error   text,
    created_at   timestamptz not null default now(),
    constraint pk_job primary key (job_id),
    constraint ck_job_status check (status in ('PENDING', 'FAILED')),
    constraint ck_job_attempts_nonneg check (attempts >= 0 and max_attempts >= 1)
);

create index ix_job_due on job (run_at) where status = 'PENDING';
