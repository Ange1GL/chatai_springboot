-- RN-07: the phone comes from the webhook and is stored as WhatsApp sent it (it is also where replies go).
create table customer (
    customer_id bigint      generated always as identity,
    wa_number   text        not null,
    name        text,                                          -- RN-08
    created_at  timestamptz not null default now(),
    constraint pk_customer primary key (customer_id),
    constraint uk_customer_wa_number unique (wa_number)
);

-- RN-32: conversation state machine lives in the database (one per customer).
-- active_appointment_id and reschedule_appointment_id have no foreign key (avoids a circular dependency
-- with appointment); the service layer enforces them.
create table conversation (
    conversation_id           bigint      generated always as identity,
    customer_id               bigint      not null,
    step                      text        not null default 'IDLE',
    selected_service_id       bigint,
    selected_date             text,                            -- YYYY-MM-DD in the shop time zone
    active_appointment_id     bigint,                          -- the current HELD, if any
    reschedule_appointment_id bigint,                          -- RN-36: the confirmed appointment being moved
    failed_attempts           integer     not null default 0,  -- RN-12
    last_message_at           timestamptz,
    created_at                timestamptz not null default now(),
    constraint pk_conversation primary key (conversation_id),
    constraint uk_conversation_customer unique (customer_id),
    constraint fk_conversation_customer foreign key (customer_id) references customer (customer_id),
    constraint fk_conversation_service foreign key (selected_service_id) references service (service_id),
    constraint ck_conversation_step check (step in (
        'IDLE', 'AWAITING_NAME', 'SELECTING_SERVICE', 'SELECTING_DAY', 'SELECTING_SLOT', 'CONFIRMING')),
    constraint ck_conversation_failed_attempts_nonneg check (failed_attempts >= 0)
);

-- History sent to the model (last N messages only).
create table conversation_message (
    conversation_message_id bigint      generated always as identity,
    conversation_id         bigint      not null,
    direction               text        not null,
    body                    text        not null,
    created_at              timestamptz not null default now(),
    constraint pk_conversation_message primary key (conversation_message_id),
    constraint fk_conversation_message_conversation foreign key (conversation_id) references conversation (conversation_id),
    constraint ck_conversation_message_direction check (direction in ('IN', 'OUT'))
);

create index ix_conversation_message_conversation on conversation_message (conversation_id, created_at);

-- RN-25: idempotency on the WhatsApp message id.
create table processed_message (
    wa_message_id text        not null,
    received_at   timestamptz not null default now(),
    constraint pk_processed_message primary key (wa_message_id)
);

-- RN-33: tokens per conversation (and in total).
create table ai_usage (
    ai_usage_id     bigint      generated always as identity,
    conversation_id bigint      not null,
    model           text        not null,
    input_tokens    integer     not null,
    output_tokens   integer     not null,
    created_at      timestamptz not null default now(),
    constraint pk_ai_usage primary key (ai_usage_id),
    constraint fk_ai_usage_conversation foreign key (conversation_id) references conversation (conversation_id),
    constraint ck_ai_usage_tokens_nonneg check (input_tokens >= 0 and output_tokens >= 0)
);

create index ix_ai_usage_conversation on ai_usage (conversation_id, created_at);
