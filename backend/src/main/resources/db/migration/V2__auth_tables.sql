-- RN-46..55: back-office users (the barbershop admin and the technical superadmin).
-- WhatsApp customers are NOT users; they live in customer.
-- "user" is a reserved word in PostgreSQL, so the table is app_user.

create table app_user (
    user_id               bigint      generated always as identity,
    email                 text        not null,               -- stored lowercase
    full_name             text        not null,
    password_hash         text        not null,               -- argon2id, never plain text, never logged
    role                  text        not null,
    is_active             boolean     not null default true,  -- disable, never delete (audit trail)
    must_change_password  boolean     not null default true,  -- RN-55
    failed_login_attempts integer     not null default 0,     -- RN-50
    locked_until          timestamptz,
    last_login_at         timestamptz,
    created_by            bigint,                              -- user that created this one (null for the seed superadmin)
    created_at            timestamptz not null default now(),
    updated_at            timestamptz not null default now(),
    constraint pk_app_user primary key (user_id),
    constraint uk_app_user_email unique (email),
    constraint ck_app_user_role check (role in ('ADMIN', 'SUPERADMIN')),
    constraint ck_app_user_email_lowercase check (email = lower(email)),
    constraint ck_app_user_failed_attempts_nonneg check (failed_login_attempts >= 0)
);

-- RN-49: short-lived access JWT + rotating refresh tokens. Only the hash is stored.
create table refresh_token (
    refresh_token_id bigint      generated always as identity,
    user_id          bigint      not null,
    token_hash       text        not null,                    -- SHA-256 of the opaque token
    family_id        uuid        not null,                    -- one family per login; reuse revokes the family
    expires_at       timestamptz not null,
    revoked_at       timestamptz,
    replaced_by_id   bigint,                                  -- set on rotation
    ip               inet,
    user_agent       text,
    created_at       timestamptz not null default now(),
    constraint pk_refresh_token primary key (refresh_token_id),
    constraint uk_refresh_token_hash unique (token_hash),
    constraint fk_refresh_token_user foreign key (user_id) references app_user (user_id)
);

create index ix_refresh_token_user on refresh_token (user_id);
create index ix_refresh_token_family on refresh_token (family_id);
create index ix_refresh_token_expires_at on refresh_token (expires_at);

-- RN-52: audit of authentication and user-management events. Never passwords or tokens.
create table auth_audit_log (
    auth_audit_log_id bigint      generated always as identity,
    event             text        not null,
    user_id           bigint,                                  -- affected user (null if the email is unknown)
    actor_user_id     bigint,                                  -- who did it (user management)
    email_attempted   text,
    ip                inet,
    user_agent        text,
    details           jsonb,
    created_at        timestamptz not null default now(),
    constraint pk_auth_audit_log primary key (auth_audit_log_id),
    constraint fk_auth_audit_log_user foreign key (user_id) references app_user (user_id),
    constraint fk_auth_audit_log_actor foreign key (actor_user_id) references app_user (user_id),
    constraint ck_auth_audit_log_event check (event in (
        'LOGIN_SUCCESS', 'LOGIN_FAILED', 'LOGIN_LOCKED', 'LOGOUT', 'TOKEN_REFRESHED', 'TOKEN_REUSE_DETECTED',
        'PASSWORD_CHANGED', 'USER_CREATED', 'USER_UPDATED', 'USER_DISABLED', 'USER_ENABLED', 'ROLE_CHANGED'))
);

create index ix_auth_audit_log_user on auth_audit_log (user_id, created_at);
create index ix_auth_audit_log_created_at on auth_audit_log (created_at);
