-- RN-38..45: blacklist by WhatsApp number, decided only by the admin.
-- wa_number is stored in canonical form (digits only, Mexican mobile "521" folded into "52").
create table blocked_customer (
    blocked_customer_id bigint      generated always as identity,
    wa_number           text        not null,
    name                text,
    reason              text        not null,                  -- internal, never shown to the customer (RN-39)
    customer_id         bigint,
    created_at          timestamptz not null default now(),
    removed_at          timestamptz,
    last_notice_at      timestamptz,                           -- RN-44: at most one notice per hour
    constraint pk_blocked_customer primary key (blocked_customer_id),
    constraint fk_blocked_customer_customer foreign key (customer_id) references customer (customer_id)
);

-- Only one active block per number; removed blocks stay as history.
create unique index uk_blocked_customer_active_number on blocked_customer (wa_number) where removed_at is null;

-- RN-45: every add/remove is audited, with the user who did it.
create table blacklist_audit_log (
    blacklist_audit_log_id bigint      generated always as identity,
    blocked_customer_id    bigint      not null,
    action                 text        not null,
    actor_user_id          bigint      not null,
    details                jsonb,
    created_at             timestamptz not null default now(),
    constraint pk_blacklist_audit_log primary key (blacklist_audit_log_id),
    constraint fk_blacklist_audit_log_blocked foreign key (blocked_customer_id) references blocked_customer (blocked_customer_id),
    constraint fk_blacklist_audit_log_actor foreign key (actor_user_id) references app_user (user_id),
    constraint ck_blacklist_audit_log_action check (action in ('ADD', 'REMOVE'))
);

create index ix_blacklist_audit_log_created_at on blacklist_audit_log (created_at);
