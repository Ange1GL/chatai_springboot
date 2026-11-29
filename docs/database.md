# Database model

Single-owner app: one barbershop managed by one person, who is the admin and also the barber. It is **not** a SaaS, so no table has `business_id` or `barber_id`.

PostgreSQL 17 (matches Supabase). The schema is written in TypeScript with Drizzle (`backend/src/database/schema/`) and versioned as plain SQL migrations (`backend/drizzle/`). Rule IDs (`RN-xx`) refer to `bussiness_rules.md`.

## Entity relationship diagram

```mermaid
erDiagram
    customers ||--o{ appointments : books
    services ||--o{ appointments : "snapshot taken"
    customers ||--o| conversations : "one each"
    services ||--o{ conversations : "selected"
    conversations ||--o{ conversation_messages : history
    conversations ||--o{ ai_usage : tokens
    customers ||--o{ blocked_customers : "optional link"
    blocked_customers ||--o{ blacklist_audit_log : audited
    users ||--o{ refresh_tokens : sessions
    users ||--o{ auth_audit_log : "affected / actor"
    users ||--o{ blacklist_audit_log : "actor"

    users {
        uuid id PK
        text email UK "lowercase"
        text full_name
        text password_hash "argon2id"
        enum role "ADMIN SUPERADMIN"
        bool is_active
        bool must_change_password
        int failed_login_attempts
        timestamptz locked_until
        timestamptz last_login_at
        uuid created_by
    }
    refresh_tokens {
        uuid id PK
        uuid user_id FK
        text token_hash UK "SHA-256"
        uuid family_id
        timestamptz expires_at
        timestamptz revoked_at
        uuid replaced_by_id
        inet ip
        text user_agent
    }
    auth_audit_log {
        uuid id PK
        enum event "LOGIN_SUCCESS LOGIN_FAILED LOGOUT ..."
        uuid user_id FK
        uuid actor_user_id FK
        text email_attempted
        inet ip
        jsonb details
    }

    shop_settings {
        smallint id PK "always 1"
        text name
        text time_zone "America/Mexico_City"
        text wa_phone_number_id
        text wa_credentials_encrypted
        smallint slot_grid_minutes "15"
        int min_lead_minutes "60"
        smallint max_window_days "30"
        smallint buffer_minutes "0-10"
        smallint hold_minutes "5"
        smallint max_active_appointments "2"
        smallint cancellation_min_hours "2"
        text blocked_message
    }
    business_hours {
        smallint weekday PK "0 Sun to 6 Sat"
        time opens_at
        time closes_at
        time break_starts_at
        time break_ends_at
    }
    time_blocks {
        uuid id PK
        timestamptz starts_at
        timestamptz ends_at
        text reason
    }
    services {
        uuid id PK
        text code UK "HAIRCUT BEARD COMBO"
        text name
        int price
        text currency "MXN"
        smallint duration_minutes "internal only"
        bool is_active
    }
    customers {
        uuid id PK
        text wa_number UK
        text name
    }
    conversations {
        uuid id PK
        uuid customer_id FK,UK
        enum step "state machine"
        uuid selected_service_id FK
        text selected_date
        uuid active_appointment_id
        uuid reschedule_appointment_id "appointment being moved"
        int failed_attempts
    }
    conversation_messages {
        uuid id PK
        uuid conversation_id FK
        enum direction "IN OUT"
        text body
    }
    processed_messages {
        text wa_message_id PK
        timestamptz received_at
    }
    ai_usage {
        uuid id PK
        uuid conversation_id FK
        text model
        int input_tokens
        int output_tokens
    }
    appointments {
        uuid id PK
        uuid customer_id FK
        uuid service_id FK
        enum status "HELD CONFIRMED CANCELLED COMPLETED NO_SHOW EXPIRED"
        timestamptz starts_at
        timestamptz ends_at
        timestamptz expires_at "while HELD"
        int price_snapshot
        smallint duration_minutes_snapshot
        text customer_name_snapshot
        uuid replaces_appointment_id FK "set when this is a new time for another appointment"
    }
    blocked_customers {
        uuid id PK
        text wa_number
        text reason "internal"
        uuid customer_id FK
        timestamptz removed_at
        timestamptz last_notice_at
    }
    blacklist_audit_log {
        uuid id PK
        uuid blocked_customer_id FK
        uuid actor_user_id FK
        enum action "ADD REMOVE"
        jsonb details
    }
```

`shop_settings`, `business_hours`, `time_blocks` and `processed_messages` have no relations. They are standalone lookup, config or idempotency tables.

## Key constraints

- **No double booking (RN-23):** `appointments_no_overlap` is a `gist` EXCLUDE constraint on `tstzrange(starts_at, ends_at, '[)')` for `HELD`/`CONFIRMED` only. With a single barber it applies to the whole table. Verified: an overlapping insert fails with `23P01`, while back-to-back and `CANCELLED` inserts pass.
- **Single shop:** `shop_settings` is a singleton (`id = 1` with a check constraint), so a second row is rejected.
- **Login (RN-46..55):** `users.role` is the `ADMIN`/`SUPERADMIN` enum; `email` is unique and must be lowercase (check constraint); users are disabled with `is_active`, never deleted. Refresh tokens store only a hash and share a `family_id` so reuse can revoke the whole login. Rules that need app logic (last superadmin cannot be disabled, lockout) live in the service layer.
- **Idempotency (RN-25):** `wa_message_id` is the primary key of `processed_messages`.
- **Money (RN-03/04):** whole units (no cents) plus currency; appointments store price and duration snapshots.
- **Blacklist (RN-38..45):** a partial unique index allows one active block per number (`removed_at IS NULL`); history stays and every add/remove goes to `blacklist_audit_log`.
- **Data checks:** `ends_at > starts_at`, buffer 0-10 min, weekday 0-6, break inside opening hours, `HELD` requires `expires_at`.

## Decisions to review

- Ids use `gen_random_uuid()` (v4) for now. `AGENTS.md` prefers UUIDv7; Postgres 17 has no native `uuidv7()`, so generate them in the app later.
- `conversations.active_appointment_id` has no foreign key (avoids a circular dependency); the service layer enforces it.
- `business_hours` supports one break per day. Several breaks would need a separate table.
- The buffer between appointments (RN-19) is applied in the availability calculation, not in the constraint.
- `users.created_by` and `refresh_tokens.replaced_by_id` have no foreign key (self references); the service layer sets them.
- Only `ADMIN` and `SUPERADMIN` exist. A permissions table was skipped on purpose; roles are checked in code (RN-51).
- No seed data yet: first `SUPERADMIN`, `shop_settings` row, catalog and hours. The superadmin seed must hash the password with argon2id (never put a plain password in SQL).

## Migration workflow (Drizzle, replaces Flyway)

Edit the TypeScript schema, then generate and review the SQL. Migrations are committed and run as a separate deploy step, never on app startup.

```bash
pnpm db:generate --name <change>   # schema diff -> new SQL file in drizzle/
pnpm db:custom --name <change>     # empty SQL file for things Drizzle cannot model (EXCLUDE, extensions)
pnpm db:migrate                    # apply pending migrations (uses DATABASE_URL from .env)
```

- **Cancellation reason (RN-56):** `appointment.cancel_reason` (CUSTOMER_LATE, CUSTOMER_NO_SHOW, PERSONAL, OTHER) and `cancel_note` (up to 500 characters). Internal: never shown to the customer; the note is cleared when the customer is anonymized.
