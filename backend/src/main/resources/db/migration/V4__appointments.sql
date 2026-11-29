-- RN-21..22: HELD -> CONFIRMED | EXPIRED; CONFIRMED -> CANCELLED | COMPLETED | NO_SHOW.
-- Only HELD and CONFIRMED occupy the agenda (see V5 for the no-overlap constraint).
create table appointment (
    appointment_id            bigint      generated always as identity,
    customer_id               bigint      not null,
    service_id                bigint      not null,
    status                    text        not null,
    starts_at                 timestamptz not null,
    ends_at                   timestamptz not null,
    expires_at                timestamptz,                      -- set while HELD (RN-22)
    -- RN-04: snapshot of price and duration at booking time.
    price_cents_snapshot      integer     not null,
    currency_snapshot         text        not null default 'MXN',
    duration_minutes_snapshot smallint    not null,
    customer_name_snapshot    text        not null,
    created_at                timestamptz not null default now(),
    confirmed_at              timestamptz,
    cancelled_at              timestamptz,
    -- RN-36: a rescheduled appointment points at the one it replaces. The old one is cancelled in the same
    -- transaction that confirms the new one, so the customer is never left with neither.
    replaces_appointment_id   bigint,
    constraint pk_appointment primary key (appointment_id),
    constraint fk_appointment_customer foreign key (customer_id) references customer (customer_id),
    constraint fk_appointment_service foreign key (service_id) references service (service_id),
    constraint fk_appointment_replaces foreign key (replaces_appointment_id) references appointment (appointment_id),
    constraint ck_appointment_status check (status in ('HELD', 'CONFIRMED', 'CANCELLED', 'COMPLETED', 'NO_SHOW', 'EXPIRED')),
    constraint ck_appointment_ends_after_start check (ends_at > starts_at),
    constraint ck_appointment_held_has_expiry check (status <> 'HELD' or expires_at is not null),
    constraint ck_appointment_price_nonneg check (price_cents_snapshot >= 0),
    constraint ck_appointment_not_self_replacing check (replaces_appointment_id is distinct from appointment_id)
);

create index ix_appointment_starts_at on appointment (starts_at);
create index ix_appointment_customer on appointment (customer_id);
create index ix_appointment_held_expiry on appointment (expires_at) where status = 'HELD';
