-- Single-owner app: one barbershop managed by one person (the admin, who is also the barber).
-- No business_id / barber_id anywhere (not a SaaS). Money is integer cents plus a currency (RN-03).
-- Primary keys are bigint identities named <entity>_id; foreign keys reuse the name of the key they reference.

-- Singleton row: shop profile and configuration. The check makes a second row impossible.
create table shop_settings (
    shop_settings_id         smallint    not null default 1,
    name                     text        not null,
    time_zone                text        not null default 'America/Mexico_City',            -- RN-14
    wa_phone_number_id       text,
    wa_credentials_encrypted text,                                                          -- AES-256-GCM, never plain
    slot_grid_minutes        smallint    not null default 15,                               -- RN-15
    min_lead_minutes         integer     not null default 60,                               -- RN-17
    max_window_days          smallint    not null default 30,                               -- RN-18
    buffer_minutes           smallint    not null default 0,                                -- RN-19
    hold_minutes             smallint    not null default 5,                                -- RN-22
    max_active_appointments  smallint    not null default 2,                                -- RN-26
    cancellation_min_hours   smallint    not null default 2,                                -- RN-35
    blocked_message          text        not null default 'Por incumplimiento, ya no es posible realizar reservas por este medio. Si consideras que se trata de un error, comunícate directamente con la barbería.', -- RN-42
    updated_at               timestamptz not null default now(),
    constraint pk_shop_settings primary key (shop_settings_id),
    constraint ck_shop_settings_singleton check (shop_settings_id = 1),
    constraint ck_shop_settings_grid_positive check (slot_grid_minutes > 0),
    constraint ck_shop_settings_buffer_range check (buffer_minutes between 0 and 10)
);

create table service (
    service_id       bigint      generated always as identity,
    code             text        not null,                    -- HAIRCUT | BEARD | COMBO
    name             text        not null,
    price_cents      integer     not null,                    -- RN-03
    currency         text        not null default 'MXN',
    duration_minutes smallint    not null,                    -- RN-01: internal, never shown to customers
    is_active        boolean     not null default true,       -- RN-05: disable, never delete
    created_at       timestamptz not null default now(),
    constraint pk_service primary key (service_id),
    constraint uk_service_code unique (code),
    constraint ck_service_price_nonneg check (price_cents >= 0),
    constraint ck_service_duration_positive check (duration_minutes > 0),
    constraint ck_service_currency_len check (char_length(currency) = 3)
);

-- RN-14: hours per weekday, in the shop time zone (local wall-clock time). A missing weekday is a closed day.
create table business_hours (
    weekday         smallint not null,                        -- 0 = Sunday .. 6 = Saturday
    opens_at        time     not null,
    closes_at       time     not null,
    break_starts_at time,
    break_ends_at   time,
    constraint pk_business_hours primary key (weekday),
    constraint ck_business_hours_weekday_range check (weekday between 0 and 6),
    constraint ck_business_hours_open_before_close check (closes_at > opens_at),
    constraint ck_business_hours_break_valid check (
        (break_starts_at is null and break_ends_at is null)
        or (break_starts_at is not null and break_ends_at is not null
            and break_ends_at > break_starts_at
            and break_starts_at >= opens_at and break_ends_at <= closes_at)
    )
);

-- RN-20: manual blocks (vacations, emergencies).
create table time_block (
    time_block_id bigint      generated always as identity,
    starts_at     timestamptz not null,
    ends_at       timestamptz not null,
    reason        text,
    created_at    timestamptz not null default now(),
    constraint pk_time_block primary key (time_block_id),
    constraint ck_time_block_ends_after_start check (ends_at > starts_at)
);

create index ix_time_block_starts_at on time_block (starts_at);
