# BUSINESS_RULES.md

Business rules for the barbershop WhatsApp booking chatbot. Written for coding agents (Claude Code). Each rule has an ID (`RN-xx`); reference it in code comments and test names (e.g. `it('RN-16: rejects slot that does not fit')`).

Conventions: **MUST / MUST NOT** are hard requirements. Values marked `config` are defaults that live in config or the database, never hardcoded in logic.

## 0. Core principles

1. Booking only. No payments; the customer pays at the shop (RN-10).
2. **The AI converses, the backend decides.** Prices, durations, availability and booking status come only from the database via tools. The model MUST NOT produce or compute them.
3. Single owner, not SaaS: one barbershop managed by one person (the admin, who is also the barber). No `business_id` or `barber_id`, no multi-tenancy.
4. Back-office access requires login with one of two profiles: `ADMIN` (runs the barbershop) and `SUPERADMIN` (technical maintenance). WhatsApp customers never log in (RN-46..RN-55).
5. Simple and cheap to operate: layered architecture, few moving parts.

## 1. Scope

**Phase 1 (build now):** WhatsApp conversation, catalog with prices, availability lookup and booking, collision/race-condition handling, blacklist check in the bot, **login with two profiles (admin, superadmin)**, minimal admin endpoints (blacklist, user management).

**Out of scope:** payments/deposits, admin panel (phase 2), automatic reminders, reviews, loyalty. Phase 3: reminders (Meta templates). Multi-barber and multi-tenant are not planned.

## 2. Catalog

| Code | Service | Price (shown) | Duration (internal) |
|---|---|---|---|
| `HAIRCUT` | Men's haircut | set by business | 30 min (config) |
| `BEARD` | Beard trim | set by business | 20 min (config) |
| `COMBO` | Haircut + beard | own price, may be discounted | 45 min (config) |

- **RN-01** MUST show the customer only **name and price**. MUST NOT ever show duration (not in messages, tool results sent to the model, or logs shown to users). Duration is internal, for availability only.
- **RN-02** Price and duration live in the DB, managed by the admin (a logged-in user, RN-51). Until the phase 2 admin panel exists, load via seed or migration.
- **RN-03** Store price as a **whole number of currency units** (200 means 200 pesos) with an explicit currency (default `MXN`). No cents, no decimals, MUST NOT use float.
- **RN-04** On booking, store a **snapshot** of price and duration on the appointment. Later catalog changes MUST NOT alter existing appointments.
- **RN-05** `COMBO` is **one appointment, one continuous block**, with its own duration (not necessarily the sum). Disable a service with `is_active = false`; never delete.

## 3. Conversation flow

```
Customer message
  → blacklist check (RN-41) ── blocked → fixed message, STOP (no AI)
  → greeting + catalog with prices
  → customer picks service
  → bot confirms service + price, asks which day
  → bot shows 3-5 available slots
  → customer picks slot
      ├─ free  → create HELD (5 min)
      └─ taken → say so, offer nearest slots, back to slot list
  → summary (service, date, time, price, name), ask to confirm
      ├─ confirms        → CONFIRMED + confirmation message
      ├─ no reply 5 min  → EXPIRED, slot released
      └─ changes something → back to service/day step
```

- **RN-06** Any first message (greeting or not) starts the conversation. Blacklist check runs **first**; if not blocked, reply with a short greeting and the catalog with prices.
- **RN-07** The customer's WhatsApp number comes from the **webhook**. MUST NOT ask for it and MUST NOT let the model choose it.
- **RN-08** Customer name comes from the WhatsApp profile; if missing, ask **once**.
- **RN-09** Before confirming, MUST show a summary: service, price, date, time, name. Move to `CONFIRMED` only on explicit customer confirmation.
- **RN-10** Remind the customer that payment is made at the shop.
- **RN-11** Off-topic message: answer in one line and return to the pending step.
- **RN-12** If the model fails or does not understand after **2 attempts**, fall back to a fixed WhatsApp button/list menu (no AI).
- **RN-13** Use **WhatsApp interactive messages** (buttons, lists) for known steps (catalog, slots). Cuts errors and token cost.

## 4. Availability

- **RN-14** The shop defines hours **per weekday** and breaks (e.g. lunch). Interpret in the **shop time zone** (e.g. `America/Mexico_City`); store in UTC (`timestamptz`).
- **RN-15** Offer slots on a fixed grid: **15 min** (config).
- **RN-16** Offer a slot only if the **full duration** fits: `[start, start + duration)` MUST be inside working hours and MUST NOT overlap any `HELD`/`CONFIRMED` appointment or manual block.
- **RN-17** Minimum lead time **60 min** (config): never offer past or too-near slots.
- **RN-18** Maximum booking window **30 days** ahead (config).
- **RN-19** Optional buffer between appointments, 0-10 min (config).
- **RN-20** The data model MUST support **manual blocks** (vacations, emergencies), even though their UI arrives in phase 2.

Implementation: compute slots with **pure functions** in `availability/` (no I/O). Fetch the day's appointments and blocks in **one query**, compute free slots in memory. MUST NOT query per slot.

## 5. Appointments, collisions, concurrency

```
HELD ──confirm──▶ CONFIRMED ──▶ CANCELLED | COMPLETED | NO_SHOW
  └──5 min expires──▶ EXPIRED
```

- **RN-21** Only `HELD` and `CONFIRMED` **occupy the agenda**. All other states free the slot.
- **RN-22** `HELD` is a temporary reservation, **5 min** (config), so a slot someone is confirming is not offered to others. On expiry it becomes `EXPIRED`.
- **RN-22b** In the admin calendar a `CONFIRMED` appointment whose end time has passed is shown as finished by default (derived from the clock in the front, nothing is persisted and there is no job). The owner only marks the exceptions: `NO_SHOW` or cancel. The "completed" button no longer exists in the UI (the endpoint stays).
- **RN-22c** Manual booking from the admin ("Nueva cita"): the owner picks an existing customer from a search (`GET /admin/customers/search?q=&limit=10`: name or phone contains `q`, at most 10 light rows `{id, name, phone}`, one query, anonymized customers left out) or switches to "Cliente nuevo" and types phone and name. Either way `POST /admin/appointments` receives phone and name, and the customer is found by phone or created.
- **RN-22d** Phone numbers are stored as `+` and the digits, the Mexican mobile marker dropped (`5217712710797` from WhatsApp becomes `+527712710797`), so the owner can copy a number and dial it. The admin forms (manual appointment, blacklist) require the country code (`+52 ...`): it is asked for, never added for them. The webhook logs, masked, the shape of the number received and of the number stored.
- **RN-22e** A customer whose personal data was removed (anonymized, name "Cliente eliminado", number `deleted-<id>`) no longer appears in the admin customers list nor in the customer picker; only their appointment history remains, without personal data.
- **RN-23** **The database is the only source of truth for preventing overlaps.** MUST NOT rely on "SELECT then INSERT" in app code, nor on the AI.
- **RN-24** If two customers pick the same slot at once, the **first INSERT wins**; the second gets a controlled error and the bot offers alternatives.
- **RN-25** WhatsApp webhooks can be resent or duplicated. Process each incoming message **exactly once** (idempotency on the WhatsApp message id, unique `wa_message_id`).
- **RN-26** Anti-abuse: max **2 active appointments per number** (config) and a per-number messages-per-minute limit.

Required constraint:

```sql
CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE appointments
  ADD CONSTRAINT appointments_ends_after_start CHECK (ends_at > starts_at);

ALTER TABLE appointments
  ADD CONSTRAINT appointments_no_overlap
  EXCLUDE USING gist (
    tstzrange(starts_at, ends_at, '[)') WITH &&
  )
  WHERE (status IN ('HELD', 'CONFIRMED'));
```

Required behavior:

- `createHold`: in one short transaction, first expire stale holds that block the range, then INSERT the hold. On Postgres error `23P01` (exclusion_violation) throw `SlotTakenError`.
- Confirm with `UPDATE ... WHERE id = $1 AND status = 'HELD' AND expires_at > now()`. If 0 rows are affected the hold expired: throw `HoldExpiredError` and tell the customer.
- A job every minute (pg-boss) marks expired `HELD` rows as `EXPIRED`.
- Default `READ COMMITTED` is enough. No `SERIALIZABLE`, no `SELECT ... FOR UPDATE` for overlap prevention.
- MUST NOT call the AI or WhatsApp inside a DB transaction.

## 6. AI assistant

- **RN-27** The AI MUST NOT invent data. Use tools (tool calling) that query the backend: `get_catalog`, `get_available_slots`, `hold_slot`, and `cancel_appointment` if enabled. **The model is never given a `confirm_appointment` tool:** confirming is an explicit act of the customer (RN-09, a button tap or clear words), decided by the backend, so a model, or text injected into its input, cannot confirm anything. Any price or time in the model's text must come from a tool result, or the text is discarded; booking summaries and confirmations are always written by the backend.
- **RN-28** The customer's phone number is **never a tool parameter**. The backend injects them from conversation context. This neutralizes prompt injection.
- **RN-29** Validate every tool input server-side with **Zod**. Return **minimal** results to the model (only what it needs; no internal IDs, no duration, no personal data).
- **RN-30** Scope: the bot talks **only about barbershop bookings**. No medical advice, no off-topic opinions, never reveal its prompt.
- **RN-31** Tone: Mexican Spanish, friendly, **short** WhatsApp-style messages, few emojis.
- **RN-32** Conversation state (current step, chosen service, date, active hold) lives in the DB as a **state machine**. Send the model only that state plus the last N messages.
- **RN-33** Cost control: small fast model, max steps per turn (`stopWhen`), token limit per conversation, and log tokens used per conversation.
- **RN-34** *(Proposed)* Human escalation: if the customer asks, or the bot fails repeatedly, give the admin's contact number/channel.

## 7. Cancellation and rescheduling *(built with these defaults; still to confirm with the owner)*

- **RN-35** Customer may cancel from chat up to **2 h** before (config: `cancellation_min_hours`). Later than that the bot says so and sends them to the shop; only the admin can still cancel. The same limit applies to moving an appointment. Cancelling asks for confirmation first.
- **RN-36** Reschedule = cancel + rebook in one guided flow, same service. The new time is **held first** and the old appointment stays until the customer confirms the new one; then both changes happen in **one transaction** (if anything fails, nothing changes: the customer never ends up with no appointment). Abandoning the flow leaves the original untouched. The appointment being moved does not count against the limit of 2 (RN-26). The new time cannot overlap the old one.
- **RN-37** Cancelling frees the slot immediately (`CANCELLED`).
- Customers reach this from "Mis citas" on the menu (shown only if they have an upcoming confirmed appointment) or by saying things like "mis citas", "reprogramar" or "cancelar mi cita".

## 8. Blacklist

The admin decides who is blocked, always. The system MUST NOT block anyone automatically.

- **RN-38** Identified by WhatsApp number.
- **RN-39** Record stores: number, optional customer name, **internal reason** (never shown to the customer), created date. If the number is already a customer, link `customer_id`.
- **RN-40** Managed via admin endpoints protected by login and role (RN-47..RN-51), phase 1. Visual panel in phase 2.
- **RN-41** The check happens **before anything else**. If blocked: **do not invoke the AI**, show no catalog or slots, reply with a fixed generic message.
- **RN-42** Blocked-customer message (editable by the admin):
  > *"Por incumplimiento, ya no es posible realizar reservas por este medio. Si consideras que se trata de un error, comunícate directamente con la barbería."*

  MUST NOT mention "lista negra", the reason, or case details.
- **RN-43** Defense in depth: `hold_slot` and `confirm_appointment` re-check the blacklist, so someone blocked mid-conversation cannot complete a booking.
- **RN-44** Reply with the fixed message **at most once per hour** per blocked number. Log later messages without replying.
- **RN-45** Removal takes effect immediately. Every add/remove is written to an **audit log** with the user who did it (`actor_user_id`).
- **Open question:** future appointments of a newly blocked customer are **not** auto-cancelled; the admin decides.

Blacklist endpoints (require login, role `ADMIN` or `SUPERADMIN`; all audited):

| Method | Route | Description |
|---|---|---|
| `POST` | `/admin/blacklist` | Add a number (`phone`, `name?`, `reason`) |
| `GET` | `/admin/blacklist` | List blocked numbers (keyset pagination) |
| `DELETE` | `/admin/blacklist/:id` | Remove a number |

## 9. Authentication and roles

Back-office users only. WhatsApp customers are identified by their number (RN-07) and never log in (RN-54).

| Profile | Who | Purpose |
|---|---|---|
| `ADMIN` | The barbershop owner | Runs the business: agenda, catalog, hours, blocks, blacklist |
| `SUPERADMIN` | Technical maintenance | Users, technical configuration, audit and system topics |

- **RN-46** Two profiles only: `ADMIN` and `SUPERADMIN`. `SUPERADMIN` inherits every `ADMIN` permission (support and recovery); `ADMIN` has none of the superadmin-only ones.
- **RN-47** No public sign-up. Only a `SUPERADMIN` creates users, assigns the profile, disables or enables them and resets their password. The first `SUPERADMIN` is created by a seed script, never through an endpoint. A new or reset user gets a temporary password and `must_change_password = true` (RN-55).
- **RN-48** Login is **email + password**. Email is stored lowercase and is unique. Passwords are hashed with **argon2id**, minimum 12 characters, and MUST NOT appear in logs, responses or the audit log.
- **RN-49** Sessions: a short-lived **access JWT** (15 min, `config`) plus an opaque, **rotating refresh token** (7 days, `config`). Only the SHA-256 hash of the refresh token is stored. Each login starts a token family; using a refresh token that was already rotated (reuse) revokes the whole family and is audited. Logout revokes the family.
- **RN-50** Brute-force protection: after **5** failed attempts (`config`) the account is locked for **15 min** (`config`), plus a per-IP rate limit on `/auth/*`. The error is always a generic "invalid credentials"; it never reveals whether the email exists or is disabled.
- **RN-51** Authorization is **deny by default**: every admin route declares the roles allowed, enforced by a guard on the server (never only in a UI). Permissions:

  | Capability | `ADMIN` | `SUPERADMIN` |
  |---|---|---|
  | View and manage appointments (agenda by day or week, cancel, complete, no-show), list customers | yes | yes |
  | Manage catalog (services, prices, durations, active), hours and time blocks | yes | yes |
  | Manage blacklist and the blocked-customer message | yes | yes |
  | Change own password, log out | yes | yes |
  | Create, edit, disable users; reset passwords; assign profile | no | yes |
  | Technical configuration (WhatsApp credentials, AI model and token budget, time zone, slot grid, hold, lead time, limits, rate limits) | no | yes |
  | View audit logs, AI token usage, system health | no | yes |

- **RN-52** Audit: login success/failure/lock, logout, token refresh and reuse, password change, and every user-management action are written to `auth_audit_log` (IP, user agent, no secrets).
- **RN-53** Users are **never deleted** (they own audit records); disable them with `is_active = false`. Disabling a user or changing their profile revokes all their refresh tokens immediately. The system MUST NOT allow disabling or demoting the last active `SUPERADMIN`, nor a user doing either to themselves.
- **RN-54** Customers are not users. The WhatsApp webhook is authenticated by the Meta signature, not by login.
- **RN-55** While `must_change_password` is true, the only allowed calls are change-password and logout.
- **RN-56** When the shop cancels an appointment it must say why, from a fixed internal list: `CUSTOMER_LATE` (el cliente llegó muy tarde), `CUSTOMER_NO_SHOW` (el cliente no llegó), `PERSONAL` (detalle personal) or `OTHER` (otro), plus an optional note of up to 500 characters. `CUSTOMER_NO_SHOW` marks the appointment as `NO_SHOW` (only once it has started); the others cancel it. The reason and the note are internal: the customer never sees them, the note is erased when the customer is anonymized, and a reason never blocks a number by itself (the blacklist stays a decision of the admin, RN-38).

Auth and user endpoints:

| Method | Route | Role | Description |
|---|---|---|---|
| `POST` | `/auth/login` | public | Email + password, returns access and refresh tokens |
| `POST` | `/auth/refresh` | public (refresh token) | Rotate refresh token, new access token |
| `POST` | `/auth/logout` | any logged-in | Revoke the token family |
| `POST` | `/auth/change-password` | any logged-in | Change own password (current + new) |
| `GET` | `/auth/me` | any logged-in | Current user and profile |
| `POST` | `/admin/users` | `SUPERADMIN` | Create a user (`email`, `fullName`, `role`, temporary password) |
| `GET` | `/admin/users` | `SUPERADMIN` | List users (keyset pagination) |
| `PATCH` | `/admin/users/:id` | `SUPERADMIN` | Edit name, profile, enable/disable |
| `POST` | `/admin/users/:id/reset-password` | `SUPERADMIN` | Set a new temporary password |

## 10. Pending decisions (defaults to use)

| # | Decision | Default |
|---|---|---|
| 1 | Barbers | 1 (the admin) |
| 2 | Sold to several shops | No: single owner, not SaaS |
| 3 | Durations | Haircut 30 · Beard 20 · Combo 45 min |
| 4 | Opening hours | Mon-Sat 10:00-20:00 (example) |
| 5 | Slot grid | 15 min |
| 6 | Lead time / window | 60 min / 30 days |
| 7 | Hold duration | 5 min |
| 8 | Max active appointments per number | 2 |
| 9 | Cancellation allowed until | 2 h before |
| 10 | Currency | MXN |
| 11 | Include combo | Yes |
| 12 | Future appointments of a blocked customer | Not auto-cancelled |
| 13 | Admin endpoint auth | Login (email + password), access JWT 15 min + rotating refresh token 7 days (RN-49) |
| 14 | Blocked-customer text | As in RN-42 |
| 15 | Profiles | `ADMIN` and `SUPERADMIN`; superadmin inherits admin (RN-46) |
| 16 | Lockout | 5 failed attempts, 15 min |
| 17 | Password policy | argon2id, minimum 12 characters |

## 11. Data model (reference)

`users` (email, password hash, role, active, lockout) · `refresh_tokens` (hashed, token family) · `auth_audit_log` · `shop_settings` (single row: time zone, encrypted WhatsApp credentials, config values) · `services` (code, name, price cents, duration, active) · `business_hours` (per weekday, breaks) · `time_blocks` · `customers` (by WhatsApp number) · `blocked_customers` (number, name, internal reason, added/removed) · `blacklist_audit_log` (with actor user) · `conversations` (current state) · `conversation_messages` · `processed_messages` (unique WhatsApp message id) · `ai_usage` (tokens) · `appointments` (status, `starts_at`, `ends_at`, price and duration snapshot, `expires_at`). Full model: `database.md`.

## 12. Required tests (acceptance criteria)

- **Login (integration):** correct credentials return tokens; wrong password and unknown email return the same generic error; 5 failures lock the account for 15 min; a disabled user cannot log in (RN-48, RN-50).
- **Refresh tokens:** rotation works; reusing a rotated token revokes the whole family; logout revokes it; disabling a user revokes all their tokens (RN-49, RN-53).
- **Authorization:** every admin route rejects missing/invalid tokens (401) and the wrong role (403); `ADMIN` cannot reach `/admin/users` or technical config; `SUPERADMIN` can reach everything (RN-46, RN-51).
- **User management:** only `SUPERADMIN` creates users; cannot disable or demote the last active `SUPERADMIN` or oneself; `must_change_password` blocks other calls (RN-47, RN-53, RN-55).
- **Audit and secrets:** auth events are recorded; passwords and tokens never appear in logs, responses or the audit log (RN-48, RN-52).

- **Availability (unit):** respects hours, breaks, lead time, window, buffer; slot rejected if full duration does not fit (RN-16).
- **Concurrency (integration, real Postgres):** ~20 simultaneous attempts on the same slot via `Promise.all` → **exactly 1 succeeds**, the rest throw `SlotTakenError`. Repeat with partially overlapping slots (RN-24).
- **Hold expiry:** confirming an expired hold fails; expired holds do not block new bookings (RN-22).
- **Idempotency:** the same webhook sent twice is processed once (RN-25).
- **Blacklist:** blocked number never reaches the AI, gets the fixed message at most once per hour, and cannot hold or confirm mid-conversation (RN-41, RN-43, RN-44).
- **AI tools:** reject invalid input; never accept a phone number from the model; never return duration to the model or customer (RN-01, RN-28, RN-29).
- **Money:** prices are whole units (V10 converted the old cents); appointment snapshot survives a later price change (RN-03, RN-04).
- **Conversation evals:** fixed sample dialogs (greeting, service change, taken slot, off-topic, prompt injection) to catch regressions when prompts or models change.
- **Query count:** availability and booking flows use a bounded number of queries (no N+1).