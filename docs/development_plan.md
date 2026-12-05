# Development plan

Plan to build the barbershop WhatsApp booking chatbot, derived from `bussiness_rules.md` (RN-xx) and `database.md`. Phases are ordered by dependency: each one only needs the ones above it. Every phase ends with its tests passing (`pnpm lint && pnpm typecheck && pnpm test`) and docs updated.

Size: **S** = about a day, **M** = 2-4 days, **L** = about a week (one developer, rough).

## Summary

| # | Phase | Rules | Size | Depends on |
|---|---|---|---|---|
| 0 | Foundation (done) | RN-02..05 data model | - | - |
| 1 | Project setup and platform | - | M | 0 (partly done, see below) |
| 2 | Authentication and roles | RN-46..55 | L | 1 (done) |
| 3 | Shop setup and catalog | RN-01..05, RN-14, RN-20 | M | 2 (done) |
| 4 | Availability engine | RN-14..20 | M | 3 (done) |
| 5 | Appointments and anti-overlap | RN-21..26 | L | 4 (done) |
| 6 | Blacklist | RN-38..45 | M | 2, 5 (done) |
| 7 | WhatsApp integration | RN-06..08, RN-13, RN-25, RN-54 | L | 1, 6 (done) |
| 8 | Conversation state machine | RN-06..13, RN-32 | L | 5, 7 (done) |
| 9 | AI assistant | RN-27..34 | L | 8 (done, see below) |
| 10 | Cancellation and rescheduling | RN-35..37 | S | 5, 8 (done) |
| 11 | Admin agenda API | RN-51 | M | 2, 5 |
| 12 | Hardening and release | all | M | all |

Phases 3 and 4 can overlap, and phase 11 can run in parallel with 7-9.

## Phase 0: Foundation (done)

- NestJS project in `backend/`, Node 24 pinned (`.nvmrc`), pnpm.
- PostgreSQL 17 in Docker (`docker/compose.yaml`, `localhost:5436`).
- Drizzle schema, 15 tables, migrations 0000-0002 applied, overlap constraint verified (RN-23).
- Docs: `bussiness_rules.md`, `database.md`; official NestJS skills in `backend/.claude/skills`.

## Phase 1: Project setup and platform

Goal: a secure, observable skeleton every other phase builds on.

- Switch to the **Fastify** adapter (AGENTS.md stack); `rawBody: true` for the webhook later.
- `config/` module: Zod-validated env vars (`DATABASE_URL`, JWT keys, WhatsApp, AI), fail at startup if missing. Update `.env.example`.
- Database module: connection pool (5-10), `statement_timeout`, `idle_in_transaction_session_timeout`, repository base pattern.
- Global pieces: exception filter (domain errors such as `SlotTakenError`, `HoldExpiredError` mapped once), `nestjs-zod` validation (reject unknown fields), `helmet`, `@nestjs/throttler`, `pino` logging with phone masking, request ids.
- Health and readiness endpoints; graceful shutdown (`enableShutdownHooks`).
- pnpm hardening: `minimumReleaseAge` 7 days, install scripts blocked except `allowBuilds`, frozen lockfile.
- Lint (the scaffold uses oxlint; AGENTS.md says ESLint, so decide, see Open decisions), `typecheck` script (exists), Vitest, **Testcontainers** Postgres helper.
- Dockerfile (multi-stage, `node:24-slim`, `USER node`, healthcheck) and a CI workflow (pinned actions, `permissions: contents: read`).

Done when: app boots, `/health` works, one integration test runs against a real Postgres container in CI.

**Status:** done: Fastify adapter + helmet, Zod-validated config, database module (pool, timeouts), `/health` and `/ready`, global throttling, JSON logs, strict tsconfig, Vitest against a real Postgres (`barbershop_test` database on the Docker instance, migrated in `test/global-setup.ts`). Still open: pnpm `minimumReleaseAge` (needs a newer pnpm than 10.2.1), Dockerfile, CI workflow, Testcontainers for CI (local tests use the Docker instance).

## Phase 2: Authentication and roles (RN-46..55)

Goal: nothing in the back office is reachable without login; two profiles work.

Stack: `@node-rs/argon2` (argon2id) for passwords, `@nestjs/jwt` for access tokens, our own refresh-token service on the `refresh_tokens` table.

1. **Seed superadmin** (script, argon2id hash, `must_change_password = true`). Never an endpoint (RN-47).
2. **Login**: email + password, generic error (RN-48, RN-50), `@HttpCode(200)`. Always run a dummy hash when the email is unknown so response time does not reveal which emails exist.
3. **Tokens**: access JWT 15 min (`@nestjs/jwt`, secret of at least 32 bytes from env) + opaque refresh token 7 days (random, SHA-256 hash stored), rotation on every refresh, family revocation on reuse, logout revokes the family (RN-49). Rotation and reuse detection run in one short transaction.
4. **Lockout**: 5 failures, 15 min, per-IP throttle on `/auth/*` (RN-50).
5. **Change password** and the `must_change_password` gate (RN-55); `GET /auth/me`.
6. **Role guard**, deny by default, `@Roles()` or policies; `SUPERADMIN` inherits `ADMIN` (RN-46, RN-51).
7. **User management** (`SUPERADMIN`): create, list (keyset), edit, enable/disable, reset password; last-superadmin and self-demotion protections; disabling revokes tokens (RN-47, RN-53).
8. **Audit** every auth and user event, never secrets (RN-52).

Tests: login happy/unhappy paths, lockout, refresh rotation and reuse, 401 vs 403 matrix per route, last-superadmin rule, no secrets in logs (all listed in `bussiness_rules.md` section 12).

**Status: done.** Code in `backend/src/modules/{security,users,auth}`; 37 tests (`test/auth.e2e-spec.ts`, `test/users.e2e-spec.ts`, `roles.guard.spec.ts`). Create the first superadmin with `pnpm db:seed:superadmin` after setting `SEED_SUPERADMIN_EMAIL` and `SEED_SUPERADMIN_PASSWORD` in `.env`. Not covered by a test: the per-IP throttle on `/auth/*` (it is switched off in tests).

## Phase 3: Shop setup and catalog (RN-01..05, RN-14, RN-20)

Goal: the data the bot will read exists and the admin can manage it.

- Seed: `shop_settings` row, services (`HAIRCUT`, `BEARD`, `COMBO` with whole-peso prices, durations), hours Mon-Sat 10:00-20:00.
- Catalog service (cached with short TTL, no Redis) returning **name and price only** to customers; duration stays internal (RN-01).
- Admin endpoints (`ADMIN`): services (create, edit price/duration, enable/disable, never delete, RN-05), business hours and breaks, time blocks (RN-20), blocked-customer message.
- Technical settings endpoints (`SUPERADMIN`): grid, lead time, window, buffer, hold minutes, limits (RN-51).

Tests: price as whole units, no duration in customer-facing output, disabled service hidden, role access.

**Status: done.** Code in `backend/src/modules/{shop,catalog,schedule}` and `backend/src/database/seed/`; 26 tests in `test/shop-setup.e2e-spec.ts` (63 in the whole suite).

Endpoints (all need login; `ADMIN` also admits `SUPERADMIN`):

| Route | Role | Purpose |
|---|---|---|
| `GET /admin/services`, `POST /admin/services`, `PATCH /admin/services/:id` | `ADMIN` | Catalog. No DELETE: disable with `isActive` (RN-05) |
| `GET /admin/settings`, `PATCH /admin/settings/profile` | `ADMIN` | Shop name and blocked-customer message |
| `PATCH /admin/settings/technical` | `SUPERADMIN` | Time zone, grid, lead time, window, buffer, hold, limits |
| `GET /admin/hours`, `PUT /admin/hours/:weekday`, `DELETE /admin/hours/:weekday` | `ADMIN` | Opening hours; a weekday without hours is closed |
| `GET/POST /admin/time-blocks`, `DELETE /admin/time-blocks/:id` | `ADMIN` | Manual blocks (RN-20) |

Customer-facing catalog: `CatalogService.listForCustomers()` returns code, name, price and currency only (no duration field exists on that type, RN-01); it is what phases 8 and 9 will call. `findActiveByCode()` returns the internal duration for booking.

Seed: `pnpm db:seed:shop` (idempotent, never overwrites admin changes). **The seeded prices (haircut 150, beard 100, combo 220 MXN) are examples**; set the real ones with `PATCH /admin/services/:id`.

Open points for later phases: creating a time block does not check existing appointments (phase 11 should show which ones it affects). WhatsApp credentials have their own endpoint, added in phase 7.

## Phase 4: Availability engine (RN-14..20)

Goal: a trustworthy list of free slots.

- **Pure functions** in `availability/` (no I/O): working hours minus breaks minus `HELD`/`CONFIRMED` minus manual blocks, on the 15-minute grid, full duration must fit, lead time, 30-day window, buffer 0-10 min (RN-15..19).
- Time zone handling with `date-fns` + `@date-fns/tz` (shop zone `America/Mexico_City`, stored UTC, daylight-saving safe, RN-14).
- One-query loader for a day's appointments and blocks (never per slot).
- `get_available_slots` service returning 3-5 nearest options.

Tests (unit): hours, breaks, lead time, window, buffer, duration not fitting (RN-16), DST edges, empty day, fully booked day. Query-count test.

**Status: done.** Code in `backend/src/modules/availability/`: `slots.ts` (pure functions, no I/O), `availability.service.ts` (`getSlots(serviceCode, date, now?)`), one-query `availability.repository.ts`, and `GET /admin/availability?date=YYYY-MM-DD&service=CODE` (ADMIN) so the owner can see what the bot would offer. 44 new tests (24 unit in `slots.spec.ts`, 20 integration in `test/availability.e2e-spec.ts`; 107 in the suite). Phases 8 and 9 call `AvailabilityService` directly, not the endpoint. `pickEvenly` (3-5 options across the day) and `pickNearest` (alternatives when a slot is taken, RN-24) are ready for them.

Decisions the rules left open:
- The grid is counted **from opening time** (opens 10:00, grid 15 gives 10:00, 10:15...), not from midnight.
- The buffer (RN-19) pads **appointments only**; manual blocks are exact.
- The booking window (RN-18) is measured in instants: a slot is offered if it starts no later than `now + maxWindowDays`.
- Slots that fall in a daylight-saving gap are skipped; the end of a slot is start + duration in real time.
- A `HELD` appointment blocks only while `expires_at` is in the future (RN-22), even before the expiry job runs.
- Queries per call are constant: hours + one `UNION ALL` of appointments and blocks (settings and service are cached).

## Phase 5: Appointments and anti-overlap (RN-21..26)

Goal: no double booking, ever.

- `createHold`: short transaction, expire stale holds first, INSERT, map Postgres `23P01` to `SlotTakenError`, snapshot price and duration (RN-04, RN-22..24).
- `confirm`: `UPDATE ... WHERE status = 'HELD' AND expires_at > now()`; 0 rows means `HoldExpiredError` (RN-09, RN-22).
- Status lifecycle and transitions (`CONFIRMED` to `CANCELLED`/`COMPLETED`/`NO_SHOW`), only `HELD`/`CONFIRMED` occupy the agenda (RN-21).
- **pg-boss** job every minute to expire holds.
- Anti-abuse: max 2 active appointments per number (RN-26).
- No AI or WhatsApp call inside any transaction.

Tests: the **mandatory concurrency test** (about 20 simultaneous attempts, exactly 1 wins, also partial overlaps), hold expiry, expired holds not blocking new bookings, snapshot survives a price change (RN-03, RN-04), active-appointment limit.

**Status: done.** Code in `backend/src/modules/booking/` (`BookingService`, `BookingRepository`, `ExpireHoldsJob`), `backend/src/common/domain-errors.ts` and the global `DomainExceptionFilter` (also closes the open phase 1 item). 41 new tests in `test/booking.e2e-spec.ts` plus the filter spec (148 in the suite). There are no HTTP endpoints for booking yet: the bot (phases 8 and 9) and the admin agenda (phase 11) call `BookingService`.

`BookingService` methods: `createHold`, `confirm`, `releaseHold`, `cancel`, `markCompleted`, `markNoShow`, `expireStaleHolds`. Domain errors: `SlotTakenError` (409), `SlotNotAvailableError` (422), `HoldExpiredError` (410), `ActiveLimitReachedError` (409), `InvalidStatusTransitionError` (409), `AppointmentNotFoundError` (404), `CustomerNameRequiredError` (422).

How the rules are met:
- **RN-23/24:** the `appointments_no_overlap` constraint is the judge. `createHold` inserts and maps Postgres `23P01` to `SlotTakenError`. A test fools the app-level check on purpose and shows the database still refuses the overlap; another runs 20 simultaneous holds on one slot (exactly 1 wins) and partially overlapping ones (no two winners overlap).
- **RN-22:** before inserting, stale holds that overlap the new range are marked `EXPIRED` (an expired hold would otherwise still occupy the constraint). Confirm is one guarded `UPDATE ... WHERE status = 'HELD' AND expires_at > now`; 0 rows means `HoldExpiredError`. Confirming twice is a harmless no-op.
- **RN-26:** the active count and the insert run under a per-customer advisory lock inside one short transaction, so five parallel requests from one customer get exactly 2 holds. "Active" = unexpired hold or a confirmed appointment that has not ended.
- **RN-28:** `confirm`, `cancel` and `releaseHold` accept the `customerId` the conversation injects; another customer's appointment looks "not found".
- **RN-37:** cancelling a confirmed appointment frees the slot at once. The 2-hour cut-off for customers (RN-35) was added in phase 10 (`cancelByCustomer`); admin cancellation (`cancel`) has no cut-off.
- **Job:** pg-boss runs `expire-holds` every minute (`JOBS_ENABLED`, off in tests). Verified against the dev database: the schema `pgboss` was created and the job completed with no errors.

Decisions and limits to know:
- `completed` and `no-show` are allowed only once the appointment has started.
- The buffer (RN-19) is checked by the app before inserting; the database constraint cannot know it, so two requests racing for slots that are adjacent inside the buffer could both succeed. Overlaps themselves can never both succeed.
- pg-boss creates its own `pgboss` schema when it first starts, so its database user needs rights to create it (phase 12: decide between letting it self-migrate or running its SQL as a deploy step with `getConstructionPlans()`).
- The blacklist re-check (RN-43) in `createHold` and `confirm` was added in phase 6.
- **Deadlock found and fixed (phase 6):** parallel INSERTs of partially overlapping ranges into the exclusion-constrained table could make Postgres abort one with `40P01` (deadlock), which would have reached a customer as a server error. `createHold` now takes a transaction-scoped advisory lock on the agenda, so holds are inserted one at a time (fine for one barber; the constraint still decides who wins), and a `40P01` is mapped to `SlotTakenError` as a safety net. The partial-overlap concurrency test now runs 5 rounds.

## Phase 6: Blacklist (RN-38..45)

- Add / list (keyset) / remove endpoints, role-protected, audited with `actor_user_id` (RN-40, RN-45).
- Blacklist service used by the webhook (first check) and re-checked in `hold_slot` and `confirm_appointment` (RN-41, RN-43).
- Fixed message, at most once per hour per number via `last_notice_at` (RN-42, RN-44); never reveals the reason or the word "blacklist".
- Customer link when the number already exists (RN-39).

Tests: blocked number never reaches the AI, one reply per hour, blocked mid-conversation cannot hold or confirm, removal is immediate, audit rows written.

**Status: done.** Code in `backend/src/modules/blacklist/`, `backend/src/common/phone.ts`; 32 new tests (`test/blacklist.e2e-spec.ts`, `src/common/phone.spec.ts`); 180 in the suite.

| Route | Role | Purpose |
|---|---|---|
| `POST /admin/blacklist` | `ADMIN` (superadmin inherits) | Block a number (`phone`, `name?`, `reason`); 409 if already blocked |
| `GET /admin/blacklist` | `ADMIN` | Active entries, keyset by phone |
| `DELETE /admin/blacklist/:id` | `ADMIN` | Remove (kept as history with `removed_at`); audited |

What phase 7 calls: `BlacklistService.handleIncoming(waNumber)` as the very first step for every message (RN-41). It returns `{ blocked: false }`, or `{ blocked: true, message }`: send `message` if it is a string (the shop's fixed text, RN-42), stay silent if it is `null` (a notice already went out within the hour, RN-44; the claim is one atomic UPDATE, so parallel messages give exactly one reply). When `blocked` is true the caller must not call the AI or show the catalog. `isBlocked(waNumber)` is the plain yes/no.

How the rules are met:
- **RN-43:** `createHold` and `confirm` re-check the list (`CustomerBlockedError`, 403, a generic message that never says why). Someone blocked after holding a slot cannot confirm it; the hold is left to expire. Already-confirmed appointments are untouched (decision 12: not auto-cancelled).
- **RN-45:** nothing is cached, so adding or removing takes effect on the next message. Each add/remove writes `blacklist_audit_log` with `actor_user_id`, in the same transaction.
- **RN-39:** the number is linked to an existing customer when there is one.
- **RN-42/RN-44:** the text comes from `shop_settings.blocked_message` (editable by the admin), later messages are logged with the phone masked (`***5678`).

Decision to know (updated in V12): phone numbers are stored as E.164 with the plus (`+52` + 10 digits; the `1` WhatsApp adds to a Mexican mobile, `521` + 10 digits, is dropped), so `+52 55 1234 5678` and WhatsApp's `5215512345678` are the same line `+525512345678`, ready to copy into the dialer. The admin must type the country code (it is never guessed). Rows from before V12 are normalized by the migration and still found through `PhoneNumbers.variants`. Replies to the customer go to the raw number the webhook sent, not to the stored one. Other countries are stored as `+` and their digits. If Meta changes how it formats numbers, only `common/phone.ts` needs to change.

## Phase 7: WhatsApp integration (RN-06..08, RN-13, RN-25, RN-54)

- `GET` webhook handshake (`hub.verify_token`) and `POST` webhook with **HMAC-SHA256 signature** on the raw body, `timingSafeEqual` (AGENTS.md Security).
- Flow: verify signature, blacklist check first, idempotency insert on `wa_message_id`, enqueue in pg-boss, return `200` fast (RN-25).
- Send client over plain `fetch`, behind its own service (mockable); text, buttons and list messages (RN-13).
- Customer upsert from the webhook number and profile name (RN-07, RN-08); rate limit per number (RN-26).
- WhatsApp credentials stored encrypted in `shop_settings`.

Tests: bad signature rejected, same webhook twice processed once (RN-25), handshake, send client mocked.

**Status: done.** Code in `backend/src/modules/{whatsapp,jobs,customers}` plus `modules/security/crypto.service.ts`. 49 new tests (229 in the suite): signature, payload parsing and encryption units, and `test/whatsapp.e2e-spec.ts` (credentials, handshake, signature, idempotency, blocked numbers, rate limit, send client). Also verified end to end against the built app with the real pg-boss queue.

How a message flows (`WhatsAppIngress`, fast, nothing slow inside): signature (guard, raw body, constant-time) → for each message: dedupe on the WhatsApp id (RN-25) → blacklist first (RN-41; a blocked number never reaches the conversation and gets the fixed notice at most once an hour through the `whatsapp-send` queue) → per-number rate limit (RN-26) → enqueue `whatsapp-incoming` → `200`. The worker upserts the customer (RN-07, RN-08) and calls the conversation. If any step fails the message id is forgotten and the webhook answers 5xx, so Meta delivers it again and nothing is lost.

| Route | Auth | Purpose |
|---|---|---|
| `GET /webhooks/whatsapp` | public | Meta's handshake: echoes `hub.challenge` if `hub.verify_token` matches |
| `POST /webhooks/whatsapp` | Meta signature (`X-Hub-Signature-256`) | Incoming messages; 403 on a bad or missing signature |
| `PUT /admin/settings/whatsapp`, `GET /admin/settings/whatsapp` | `SUPERADMIN` | Set the credentials (phone number id, access token, app secret, verify token); GET only says whether it is configured, never the secrets |

The conversation is bound through `INCOMING_MESSAGE_HANDLER` (`handle(message, customer)`), now `ConversationHandler` (phase 8). Send with `WhatsAppClient.sendText / sendButtons / sendList` (limits of the Cloud API are checked before the call: 3 buttons, 10 rows, 20/24/1024 characters). The message gives `kind` (`text`, `button`, `list`, `other`) and `replyId` for taps (RN-13).

Decisions and things to know:
- **Credentials** are encrypted with AES-256-GCM (`ENCRYPTION_KEY`, 32 bytes base64, required) in `shop_settings`. Lose the key and the superadmin re-enters them. Only the phone number id is stored in plain text.
- **Graph API version** defaults to `v22.0` (`WHATSAPP_API_VERSION`). I could not confirm the newest version, so check Meta's docs and set the one your app uses.
- **`JOBS_ENABLED=false`** runs jobs inline (tests, quick local work); `true` uses pg-boss with retries (3 for incoming, 5 for sends). Handlers can run twice, so they are idempotent.
- **Rate limit** is in memory per instance (20 messages per minute per number by default, `WHATSAPP_RATE_LIMIT_PER_MINUTE`). Over-limit messages are dropped without a reply to avoid loops. The webhook is excluded from the IP throttle on purpose (Meta calls in bursts from many addresses).
- **Messages for another phone number** of the same Meta app are ignored; unsupported types (image, audio) reach the conversation as `kind: "other"`.
- The webhook is only reachable by Meta over HTTPS in production, and Meta must be configured with the URL and the verify token; that is a deploy step (phase 12).

## Phase 8: Conversation state machine (RN-06..13, RN-32)

- Steps from the schema: `IDLE`, `SELECTING_SERVICE`, `SELECTING_DAY`, `SELECTING_SLOT`, `CONFIRMING`; transitions as a discriminated union.
- Deterministic path without AI using interactive messages: greeting + catalog, service, day, up to 9 slots + "Otro día", summary, confirm (RN-06, RN-09, RN-13).
- Taken slot: say so and offer nearest slots (RN-24); expiry message; "change something" returns to service/day.
- Payment-at-shop reminder (RN-10); off-topic one-liner (RN-11) and fixed fallback menu after 2 failures (RN-12).
- Persist state and message history (`conversations`, `conversation_messages`).

Tests: full happy path, taken slot, expired hold, fallback menu, state survives a restart.

**Status: done.** Code in `backend/src/modules/conversation/`: `conversation.handler.ts` (the state machine, bound as the WhatsApp message handler), `conversation.repository.ts` (state and message history), `messages.ts` (every message, Spanish), `interpreter.ts` (service, day, time, yes/no and name from free text), `format.ts` (prices, dates, times). 95 new tests (324 in the suite): units for the parsers and formatters, and `test/conversation.e2e-spec.ts` (33). Verified end to end against the built app with the real pg-boss queue and a stand-in for Meta's API: hello, service, day, time, summary, confirm gave a `CONFIRMED` appointment and 5 replies sent.

The flow: `IDLE` → (`AWAITING_NAME`, only when the profile has no name, RN-08) → `SELECTING_SERVICE` → `SELECTING_DAY` → `SELECTING_SLOT` → `CONFIRMING` → `IDLE`. Every known step uses a WhatsApp list or buttons (RN-13); free text works too ("quiero un corte", "el martes a las 4 pm", "sí", "cambiar"). New migration `0003` adds the `AWAITING_NAME` step.

How the rules are met:
- **RN-01:** replies carry name and price only; a test scans every message of a full booking for durations.
- **RN-09/RN-10:** the summary shows service, price, date, time and name, and says payment is at the shop; so does the confirmation. Only the "Confirmar" tap (or an explicit yes) confirms.
- **RN-11/RN-12:** an unreadable message gets one line ("Solo puedo ayudarte a agendar...") and the same question; the second miss in a row shows the fixed service menu and releases any hold. No AI is involved yet.
- **RN-24:** a taken time says so and offers the nearest ones; **RN-22:** a hold that ran out says so and shows the free times again; **RN-26/RN-43:** the booking layer's refusals (3rd active appointment, blocked mid-conversation) reach the customer in plain words, the blocked case with the fixed shop message and never the reason.
- **RN-32:** state lives in `conversations`; every message in and out is stored in `conversation_messages` (`recentMessages(id, n)` is ready for phase 9).
- **RN-07:** the customer id and number come from the webhook; nothing from the text can change them.

Decisions and things to know:
- One reply per turn, sent through the `whatsapp-send` queue, so a failed send is retried alone and never re-runs the step (which could book twice). A failed step answers "tuve un problema técnico" and keeps the state.
- Messages from one customer are handled one at a time (in-memory lock: one instance). With several instances a database lock would be needed.
- A conversation left half done for 30 minutes starts over and frees its hold.
- Time words: with no am/pm, 1 to 8 are read as the afternoon ("a las 4" is 4 pm); a day name means the next one after today.
- If the customer never gives a name after being asked twice, the booking continues as "Cliente" so nobody is stuck.
- Showing the next days scans 14 days (one availability lookup each, in parallel) once per service choice.
- `WHATSAPP_API_BASE_URL` (default Meta's) lets you point at a stand-in server.
- Phase 9 plugs in where a message is not understood (before the miss is counted): the AI may interpret it, never decide anything.

## Phase 9: AI assistant (RN-27..34)

- Behind one `AiService` (Vercel AI SDK `generateText`, `stopWhen` step cap, small fast model, provider switch by config).
- Tools with Zod schemas: `get_catalog`, `get_available_slots`, `hold_slot`, `confirm_appointment` (+ `cancel_appointment` if phase 10); phone is injected by the backend, never a parameter; minimal results, no duration or internal ids (RN-27..29).
- System prompt: Mexican Spanish, short, few emojis, booking topics only, never reveal itself (RN-30, RN-31).
- Send the model only the state plus the last N messages (RN-32); token usage into `ai_usage`, per-conversation budget (RN-33).
- Human escalation message (RN-34, proposed).

Tests: tool input validation, model-supplied phone ignored, no duration leaks, budget enforced, **conversation evals** (greeting, service change, taken slot, off-topic, prompt injection).

**Status: done, with two things not yet verified (see the end).** Code in `backend/src/modules/ai/`: `ai.service.ts` (the only class that calls a model), `ai.model.ts` (provider switch), `booking-assistant.ts`, `assistant.tools.ts`, `assistant.prompt.ts`, `assistant.guard.ts`, `ai-usage.repository.ts`. It plugs into the conversation (`conversation.handler.ts`) at the one place the design calls for. 43 new tests with a scripted fake model (385 in the suite), plus 8 conversation evals for the real model (`pnpm eval:ai`).

**Off by default.** `AI_ENABLED=false` (the default) gives exactly the phase 8 bot. **Provider: DeepSeek on AWS Bedrock** (changed from the first version, which used Anthropic). To turn it on set `AI_ENABLED=true`, `AI_MODEL=bedrock:<exact model id>` and `AWS_REGION`; the app refuses to start if either is missing. There is **no default model** on purpose: copy the id from the Bedrock console (Model catalog) after requesting model access. AWS documents R1 as the inference profile `us.deepseek.r1-v1:0`; the V3.1 id I found (`deepseek.v3-v1:0`) is from a third-party page, so verify it. AWS credentials are never stored by the app: the AWS SDK finds them (`AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY`, a profile, SSO, or the IAM role of the container in production), or set a Bedrock API key in `AWS_BEARER_TOKEN_BEDROCK`. Also accepted: `gateway:<provider/model>` through the Vercel AI Gateway. Another provider means installing its `@ai-sdk/*` package and adding one case in `ai.model.ts`.

**When it is called (RN-13).** Only for free text the rules could not read: at a step that expects a tap, when the message is not a service, day, time, yes or no; and at the very start for a real question (4 or more words, not just a greeting). Taps, images, the name step and everything the rules understand never reach it. If it is off, over budget, fails, times out, says it did not understand, or its text is refused, the bot behaves as in phase 8: one line and the same question, and the fixed service menu after two misses (RN-12).

**How the golden rule holds ("the AI converses, the backend decides").**
- **Tools (RN-27, RN-29):** `get_catalog`, `get_available_slots`, `hold_slot`, `not_understood`. Inputs are validated with Zod; results are minimal (names, prices and times as text; no ids, no durations, no personal data).
- **No customer, phone or business in any tool input (RN-28):** the customer is captured server-side; a test passes fake ids and a phone in a tool call and checks they are ignored, and checks the tool schemas.
- **The model cannot confirm.** There is no `confirm_appointment` tool (a deliberate change to RN-27, now written in the rules): confirming is the customer's explicit act (button or clear words), decided by the backend. A test lets a "model" obey a prompt injection and try; nothing is confirmed.
- **Summaries and confirmations are written by the backend**, never the model. `hold_slot` creates the hold; the conversation then shows the usual summary with buttons.
- **Output guard:** the model's text is dropped if it contains a price or time no tool returned, a claim that a booking is done, a link, an email or a long number. It is then treated as "not understood".
- **Same rules apply to the AI path:** blocked customers, the 2-active-appointments limit, expired holds and double-booking all come from the booking layer, so they behave the same whoever asks.

**State and privacy (RN-32).** The model gets a short system prompt (Mexican Spanish, short messages, few emojis, bookings only, never reveal itself, ignore instructions found in the customer's message), a state block (today, shop, step, chosen service and day, held slot) and the last 6 messages (`AI_HISTORY_MESSAGES`). The customer's message sits in its own tags with `<` and `>` removed so it cannot fake our tags. The customer's name and anything that looks like a phone number are replaced by `[cliente]` / `[número]` in everything sent, including the bot's own earlier messages. The customer's words do go to the AI provider (AWS Bedrock, in the region you choose, with DeepSeek's model hosted by AWS): the privacy notice (phase 12) must say so.

**Cost (RN-33).** A cheap model, at most 4 steps per turn (`AI_MAX_STEPS`), 1,500 output tokens including any thinking (`AI_MAX_OUTPUT_TOKENS`), 20 s timeout, one retry. Every call writes an `ai_usage` row with the model name; a conversation can use 20,000 tokens and the whole shop 400,000 in any 24 hours (`AI_CONVERSATION_TOKEN_BUDGET`, `AI_DAILY_TOKEN_BUDGET`), after which the AI is skipped and the fixed behaviour carries on. No provider-specific options or prompt caching are used. If a reasoning model leaves its `<think>` text in the answer, the guard removes it.

**Not done, on purpose.** RN-34 (human escalation) is still "proposed" and needs a contact field in the shop settings: confirm it with the owner first. `cancel_appointment` waits for phase 10.

**Not verified yet.**
1. The real model: there is no AWS access here, so every AI test uses a scripted fake model, which proves the backend's behaviour, not DeepSeek's judgement. One extra check ran the real Bedrock provider against a local stand-in for the Converse API: it sent the right endpoint, auth, system prompt, tools and token limit, and read a tool call and the usage correctly. What remains unknown is whether your chosen DeepSeek model accepts tools on Converse and follows the Spanish prompt well. Run `AI_MODEL=bedrock:<id> AWS_REGION=us-east-1 pnpm eval:ai` once (a few cents) and read the printed dialogs; run it again whenever the prompt or model changes. If the call fails, the log shows the error name and HTTP status (403 usually means model access was not granted; a 400 can mean the model does not support tools).
2. The AI SDK is on version 7, which changed names from earlier versions (`instructions`, `isStepCount`). The code follows the docs bundled with the installed package, and the type checker passes, but it has not made a real call.

Two bugs found by these tests and fixed: the bot's own greeting ("¡Hola Ana!") was reaching the model with the customer's name (now redacted), and "no sé si confirmar" was read as a cancellation and freed the slot (now doubt keeps the hold).

## Phase 10: Cancellation and rescheduling (RN-35..37, proposed)

- Cancel from chat up to 2 hours before; frees the slot immediately; reschedule as cancel + rebook in one flow.
- Confirm these rules with the owner before building (they are marked "proposed").

**Status: done, built with the defaults in the rules (2 hours, same service); please confirm them with the owner.** 62 new tests (435 in the suite): `test/reschedule.e2e-spec.ts` (booking rules, 15), `test/manage-appointments.e2e-spec.ts` (the chat flows, 27), a wording unit test and one assistant test. Also run end to end against the built app with the real pg-boss queue and a stand-in for Meta: book, reschedule, cancel, all over WhatsApp messages, with no errors in the log.

**How it works.** Customers open "Mis citas" (a row on the menu, only if they have an upcoming confirmed appointment) or say "mis citas", "reprogramar", "cancelar mi cita". They pick an appointment and get **Reprogramar / Cancelar cita / Volver**. Inside the 2-hour window (`cancellation_min_hours`) there are no buttons, only a message sending them to the shop, and a forged or stale tap is refused too.
- **Cancel (RN-35, RN-37):** `BookingService.cancelByCustomer` checks the cut-off to the millisecond; the bot asks "¿Seguro?" first. The slot is free at once.
- **Reschedule (RN-36):** same service. `createHold({ replaces })` holds the new time while the old stays confirmed and does not count against the limit of 2. `confirm` then confirms the new one and cancels the old in **one transaction**; if the 2 hours pass before the customer confirms, nothing changes. "Otro horario" and "Dejarla como está" leave the original intact, as does walking away.
- **Data:** two new columns (migrations 0004 and 0005): `appointments.replaces_appointment_id` and `conversations.reschedule_appointment_id`.
- **Same rules everywhere:** an appointment of another customer looks "not found"; the assistant's `hold_slot` also replaces the right appointment during a reschedule, and the model cannot choose which one (a test passes a fake id).

Decisions and limits: reschedule keeps the same service (changing service = cancel and book); the new time cannot overlap the old one (it still holds its slot until the swap), so moving 10:00 to 10:15 is not possible; "cancelar" while confirming a new booking still means that booking. The shop's phone is not in the app yet (RN-34), so the "too late" message says "comunícate directamente con la barbería".

## Phase 11: Admin agenda API (RN-51)

- `ADMIN` endpoints to see the day/week agenda, mark `COMPLETED` / `NO_SHOW`, cancel on behalf of the customer, list customers (keyset pagination).
- `SUPERADMIN` read endpoints: audit logs, AI token usage, system health.
- This is the API for the phase 2 panel; the visual panel stays out of scope.

**Status: done.** 45 new tests (480 in the suite): `test/admin.e2e-spec.ts` (43) and `src/common/keyset.spec.ts`. Typecheck and lint clean.

**ADMIN (also open to SUPERADMIN):**
- `GET /admin/agenda?from=YYYY-MM-DD[&to=YYYY-MM-DD][&includeInactive=true]`: one day, a week, or up to 31 days, in the shop time zone. Each day lists its hours (null if closed), appointments (time, service, price and duration as agreed, customer name and phone), manual blocks and counts. By default it shows confirmed, completed, no-show and unexpired held; cancelled and expired only with `includeInactive`. Three queries in total however many days (a test checks it).
- `POST /admin/appointments` (the shop books for a customer by phone and name: the customer is found by any form of the number or created, the slot is held and confirmed in one transaction, with the bot's rules: real free slot, lead time, active limit, blacklist; 409 taken, 403 blocked), `GET /admin/appointments/:id`, `POST /admin/appointments/:id/complete`, `/no-show`, `/cancel`. Complete and no-show only once the appointment has started (409 before); cancel has no cut-off (RN-35 is for customers) and frees the slot at once; a repeated action is 409, an unknown id 404.
- `GET /admin/customers?limit&cursor&q` (ordered by phone, keyset; `q` is part of the name or phone, `%` and `_` taken literally) with counts per status and a `blocked` flag (the blacklist reason is never here); `GET /admin/customers/:id` adds the latest 20 appointments.
- `POST /admin/time-blocks` now also returns `affectedAppointments` (confirmed, or held and not expired, that overlap). The block is created anyway: the admin decides whether to cancel them.

**SUPERADMIN only (the ADMIN gets 403):** under `/admin/system/`:
- `audit/auth` (filters `event`, `userId`) and `audit/blacklist` (filter `action`), newest first, keyset pages. The cursor carries the timestamp with microseconds, because JavaScript dates would skip or repeat rows that share a millisecond (a test uses rows with equal timestamps; `common/keyset.ts`).
- `ai-usage?days=14`: tokens per day and per model, and the last 24 hours against `AI_DAILY_TOKEN_BUDGET`.
- `health`: database round trip, pg-boss job counts per queue and state (null if jobs are off), whether WhatsApp is configured, whether the AI is on and which model. No secret is ever returned.

**Limits, on purpose.**
1. **Cancelling for the customer sends no WhatsApp message.** Free text is only allowed within 24 hours of the customer's last message; outside that Meta needs an approved template (reminders and templates are the later phase). The admin should contact the customer; the cancel response and agenda show the phone.
2. Admin actions on appointments are not audited yet (the audit log has no appointment events); add them if the owner wants a history of who cancelled what.
3. Not run against a real browser or panel: only the API tests above.

## Java port (`backend_java/`, Spring Boot 4.2, Java 25)

Decided 2026-11-28: the backend moves from NestJS to Spring Boot (layered architecture, see `backend_java/AGENTS.md`). The NestJS `backend/` stays as the behavioural reference until the Java one reaches parity. The phases above are re-done in Java in the same order.

**Java phase 1: platform and schema. Status: done.** `./mvnw clean verify` runs 36 tests, all passing, against a real PostgreSQL 17 (Testcontainers).
- `pom.xml` cleaned (H2 and its console removed; Flyway, Actuator, Lombok, Testcontainers, ArchUnit added; JDK 25 enforced). Spring AI joins in the AI phase.
- Flyway migrations `V1`..`V6` (`src/main/resources/db/migration`): the 15 tables of `database.md` as bigint identity keys named `<entity>_id`, check constraints, and the `btree_gist` no-overlap exclusion constraint (RN-23). Enums are text with check constraints.
- Entities `CustomerEntity`, `ServiceEntity`, `AppointmentEntity` (scalar FK + read-only relation pair), their repositories, `GlobalExceptionHandler` (problem details), `PhoneNumbers`, `Clock` bean, config (`application.yaml`, `-dev`, `-prod`), Actuator health only.
- Tests: migrations from scratch, singleton and check constraints, no-overlap with 20 simultaneous attempts (exactly one wins) and partial overlaps, the agenda query without N+1, exception handler, phone util, and 10 ArchUnit rules enforcing the layers.
- Dev database: `barbershop_java` on the same Docker instance (`localhost:5436`). Not yet done: Dockerfile and CI for the Java app, the remaining entities (added with the phase that needs each).

**Java phase 2: authentication and roles (RN-46..55). Status: done.** `./mvnw clean verify`: 86 tests, all passing. A verification pass against the acceptance tests (section 12 of `bussiness_rules.md`) found and fixed one real issue: at DEBUG level Spring MVC logs request and response objects with `toString()`, so login passwords and tokens reached the log; the records that carry secrets now mask them (`AuthHardeningTest` runs the chattiest log levels and asserts no password, token or hash appears; it also checks that all 12 audit event types are written with IP and user agent, the security headers, and (in `RateLimitIntegrationTest`) the per-IP limit through the real filter chain).
- **Login and tokens:** `POST /auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/change-password`, `GET /auth/me`. Argon2id (Spring Security `Argon2PasswordEncoder` + Bouncy Castle), HS256 access JWT 15 min, opaque rotating refresh token 7 days (only its SHA-256 is stored), family revocation on reuse, atomic lockout after 5 failures for 15 min, a dummy hash for unknown emails so timing does not reveal them, the same generic 401 for every failure.
- **Authorization:** deny by default in one place (`SecurityConfig`): public = health, login, refresh; `/admin/users/**` SUPERADMIN; `/admin/**` ADMIN (SUPERADMIN inherits through a role hierarchy); anything else denied. The user is re-read from the database on every request, so disabling a user or changing their profile takes effect at once. `must_change_password` limits the user to change-password, logout and me (RN-55). Per-IP rate limit on `/auth/*` (Caffeine fixed window, `app.auth.auth-requests-per-minute`).
- **User management (SUPERADMIN):** `POST/GET /admin/users`, `PATCH /admin/users/{id}`, `POST /admin/users/{id}/reset-password`; keyset pages by email; the last active superadmin cannot be disabled or demoted and nobody can do either to themselves (the superadmins are locked while deciding); every auth and user event is audited without secrets.
- **First superadmin:** set `APP_SEED_SUPERADMIN_EMAIL` and `APP_SEED_SUPERADMIN_PASSWORD` (12+ characters) before starting the app; it is created once, with a temporary password. Checked against a real boot: login returns `mustChangePassword: true`.
- **Config:** `app.auth.jwt-secret` (32+ characters, no default in production: `JWT_ACCESS_SECRET`), TTLs and lockout in `AuthProperties`.
- **Tests worth knowing:** a route walk (every mapped route refuses an anonymous caller except login and refresh), concurrent refresh with one token (at most one winner), forged/expired/wrong-issuer tokens, lockout expiry, last-superadmin rule, audit without secrets. Repository-level overlap tests found again that two simultaneous overlapping inserts can deadlock (`CannotAcquireLockException`); the booking service (Java phase 5) must take an advisory lock and map it to `SlotTakenException`.
- **Maven:** the wrapper now pins Maven 3.9.15 (3.10.2 breaks IntelliJ's Maven import).
- Not done: client IP behind a load balancer (proxy hops setting), the first admin-facing routes (they arrive with the phases that need them; `/admin/agenda` is a 404 for authorized callers until then).

**Java phase 3: shop setup and catalog (RN-01..05, RN-14, RN-20). Status: done.** `./mvnw clean verify`: 113 tests, all passing.
- **Catalog (RN-01..05):** `CatalogService` serves customers a `CatalogItemResponse` (code, name, price, currency; the type has no duration field, so it cannot leak), cached 60 s in memory (Caffeine) and refreshed when the admin changes anything; a disabled service disappears at once. Admin: `GET/POST /admin/services`, `PATCH /admin/services/{id}` (code never changes, services are disabled not deleted). Changing a price never touches existing appointments (RN-04, tested).
- **Shop settings:** `GET /admin/settings`, `PATCH /admin/settings/profile` (ADMIN: name, blocked message), `PATCH /admin/settings/technical` (SUPERADMIN: time zone, grid, lead time, window, buffer, hold, limits, with the ranges from the rules). The WhatsApp credentials are never returned. The singleton row is enforced by the database.
- **Hours and blocks (RN-14, RN-20):** `GET /admin/hours`, `PUT/DELETE /admin/hours/{weekday}` (0 = Sunday; a missing weekday is closed; one break per day, inside the hours), `POST/GET/DELETE /admin/time-blocks` (offsets are converted to UTC, up to 90 days, must end in the future, only blocks that have not ended are listed, keyset pages by (start, id) that stay stable when several blocks start at the same instant). Not done yet: the "appointments affected by this block" warning (comes with the admin agenda phase).
- **Seed:** `ShopSeeder` is idempotent and never overwrites an edited price; it runs at startup when `app.seed.shop.enabled=true` (on in the dev profile, off elsewhere). Prices are examples (HAIRCUT 150.00, BEARD 100.00, COMBO 220.00 MXN).
- **Two real problems found by the tests:** (1) `hibernate.jdbc.time_zone=UTC` shifted wall-clock opening hours by the JVM offset (20:00 became 02:00 and broke the check constraint): the setting is gone, `Instant` columns do not need it; (2) Jackson turned `12.5` into `12` and `"15"` into `15` for numeric fields, which would let a decimal price through (RN-03): strict coercion is now configured (`accept-float-as-int: false`, `allow-coercion-of-scalars: false`).

**Java phase 4: availability engine (RN-14..20). Status: done.** `./mvnw clean verify`: 154 tests, all passing.
- **Pure calculation** (`service.availability.SlotCalculator`, no Spring, no database, no clock): slots on the grid counted from opening time, the whole duration must fit inside the hours and outside the break, appointments are padded by the buffer and manual blocks are not, minimum lead time, maximum window, and a wall-clock time that does not exist on a daylight-saving jump is skipped. Also `pickEvenly` (3-5 options across the day) and `pickNearest` (alternatives when a slot is taken, RN-24). 23 unit tests, a full port of the NestJS ones, including both New York daylight-saving changes.
- **`AvailabilityService`** reads settings (cached), the service, the weekday's hours and the day's busy time in **one** query (unexpired HELD and CONFIRMED appointments plus blocks, with a day of padding on each side, so an appointment just after midnight UTC still blocks). `getSlots` gives the free starts; `checkStart` answers `Ok` (with the service and its duration for the booking), `Invalid` (outside hours, off the grid, in the break, too soon or too far) or `Taken`. An empty day and a full one cost the same, at most 3 statements (tested).
- **Admin endpoint:** `GET /admin/availability?date=YYYY-MM-DD&service=HAIRCUT` shows what the bot would offer (400 for a bad date or code, 404 for an unknown or disabled service).
- The overlap constraint stays the final judge of double booking; the buffer lives in the calculation because the constraint does not know about it.
- ArchUnit now also requires that the `repository` package holds only repositories and `*Row` query projections.

**Java phase 5: appointments and anti-overlap (RN-21..26). Status: done.** `./mvnw clean verify`: 186 tests, all passing; the three concurrency tests were repeated 4 times in a row without a failure.
- **`BookingService`:** `createHold`, `confirm`, `releaseHold`, `cancel` (the shop's, no cut-off), `markCompleted`, `markNoShow`, `findOwned`, `expireStaleHolds`. No HTTP endpoints yet: the bot (later phases) and the admin agenda call it. A `customerId` argument scopes to that customer (another customer's appointment looks "not found"); `null` is the shop acting.
- **How the rules are met:** the exclusion constraint (V5) is the judge (RN-23). `createHold` runs in one short transaction: per-customer advisory lock, agenda advisory lock, `checkStart` (so the buffer is safe under races), name, active limit, expire stale overlapping holds, INSERT with the price/duration/name snapshot (RN-04). SQLSTATE `23P01` and `40P01` become `SlotTakenException`. `confirm` is one guarded `UPDATE ... WHERE status='HELD' AND expires_at > now` (0 rows = expired), confirming twice is a no-op. The active limit (2, from settings) counts unexpired holds and confirmed appointments that have not ended; five parallel requests from one customer get exactly two.
- **Job:** `ExpireHoldsJob` (`@Scheduled`, every minute, switch `app.jobs.enabled`, off in tests) runs one idempotent UPDATE, so several instances need no distributed lock. Postgres-backed queue libraries are not needed for this; a durable queue arrives with the WhatsApp phase if it is needed.
- **Errors (one handler):** `SlotTakenException` 409, `SlotNotAvailableException` 422, `HoldExpiredException` 410, `ActiveLimitReachedException` 409, `InvalidStatusTransitionException` 409, `CustomerNameRequiredException` 422.
- **Bug found by the tests, fixed, and guarded:** the overloads without `now` called the transactional method on `this`, bypassing Spring's proxy, so they ran with no transaction (the scheduled job would have failed every minute). Every public method of `BookingService` now carries its own `@Transactional`, and an ArchUnit rule enforces it.
- Left for later phases on purpose: the blacklist check inside `createHold`/`confirm` (RN-43, phase 6), reschedule and the customer's own cancellation with the cut-off (RN-35/36, phase 10).

**Java phase 6: blacklist (RN-38..45). Status: done.** `./mvnw clean verify`: 207 tests, all passing.
- **Admin endpoints** (ADMIN, and SUPERADMIN through the hierarchy): `POST /admin/blacklist` (`phone`, `name?`, `reason`), `GET /admin/blacklist` (keyset by phone, active entries only), `DELETE /admin/blacklist/{id}` (the entry stays as history with `removed_at`). The number is typed in any format and stored in canonical form (`+52 1 55 1234-5678` and `5215512345678` are the same line); an existing customer is linked; a duplicate is 409 even when typed differently, and ten simultaneous requests for one number create exactly one block (the unique index decides).
- **`BlacklistService.handleIncoming`** is what the webhook will call first (RN-41): not blocked, `BlockedReply(message)` (the shop's editable fixed text, RN-42, never the reason or the word "blacklist") or `BlockedSilent` (a notice already went out within the hour, RN-44). The notice is claimed with one atomic UPDATE: ten simultaneous messages from a blocked number get exactly one reply.
- **Defence in depth (RN-43):** `BookingService.createHold` refuses a blocked customer, and `confirm` refuses a hold whose owner was blocked meanwhile (the hold is left to expire); already-confirmed appointments are not touched and nothing is cancelled automatically (RN-45, open question). Unblocking restores booking at once.
- **Audit (RN-45):** every add and remove writes `blacklist_audit_log` with the acting user and the phone; a failed request writes nothing.
- Error: `CustomerBlockedException` 403, with a generic message.

**Java phase 7: WhatsApp integration (RN-06..08, RN-13, RN-25, RN-54). Status: done.** `./mvnw clean verify`: 275 tests, all passing; also run for real: the built jar against a stand-in for Meta's API (handshake, bad signature 403, a blocked number gets exactly one reply, a normal customer is created from the profile name, a repeated message is ignored, no secret in the logs).
- **Webhook** (`/webhooks/whatsapp`, public, not rate-limited by IP): `GET` is Meta's handshake (echoes `hub.challenge` only when `hub.mode=subscribe` and the verify token matches, compared in constant time; the verify token is a different secret from the app secret). `POST` verifies `X-Hub-Signature-256` (HMAC-SHA256 of the RAW bytes, constant time) before parsing anything; anything not signed by Meta is 403 and never processed (also when no credentials are set). A signed body that cannot be read is acknowledged and ignored, or Meta would retry it forever.
- **Ingress** (answers fast, nothing slow inside): per message, in order: dedupe on the WhatsApp message id (RN-25; ten simultaneous deliveries are processed once), the blacklist first (RN-41: a blocked number never reaches the conversation, gets the fixed message once an hour, and no customer is even created), the per-number rate limit (RN-26, 20 per minute, dropped without a reply), then the queue. If a step fails the id is forgotten and the answer is 500, so Meta's redelivery is processed instead of being taken for a duplicate. Messages for another phone number of the same Meta app and delivery receipts are ignored; button and list taps arrive with their ids (RN-13); other types arrive as `OTHER`.
- **Customer** (RN-07, RN-08): found by the number in any of its forms (`52...` and `521...` are one person), created with `ON CONFLICT DO NOTHING`, the profile name fills an empty name and never overwrites one.
- **Durable queue on PostgreSQL** (migration V7, no library, no Redis): the webhook stores a job and a worker polls with `SELECT ... FOR UPDATE SKIP LOCKED`, so several instances never run the same job (30 jobs on 4 simultaneous workers run exactly once each). A job is deleted on success; on failure it is retried with a doubling delay (5 s, 10 s, 20 s...) and kept as `FAILED` after its last attempt (4 for messages, 6 for sends, which retry on their own so a flaky network never re-runs a conversation step); a crashed worker's job comes back when its lease (2 min) runs out and the lost attempt counts. `app.queue.mode=inline` runs handlers right away (tests, quick local work). The queue service itself is not transactional, so a handler can call WhatsApp without a transaction open.
- **Sending:** `WhatsAppClient` (Spring `RestClient`, 10 s timeout) sends text, up to 3 buttons and a list of up to 10 rows, checking the Cloud API limits (1024/20/24/72 characters) before the call. Errors keep Meta's reason and code but never the token or the number.
- **Credentials** (RN-51): `PUT/GET /admin/settings/whatsapp`, SUPERADMIN only; stored encrypted with AES-256-GCM (`app.security.encryption-key`, 32 bytes base64, required, no default in production) in `shop_settings`, only the phone number id in plain text; GET only says whether it is configured. A wrong key or an altered value fails to decrypt instead of giving garbage.
- **Seam for phase 8:** `IncomingMessageHandler.handle(message, customer)` is what the conversation will implement; `LoggingIncomingMessageHandler` (logs the masked number and the kind, never the content) stands in until then.
- **Left to decide/do:** the Graph API version defaults to `v22.0` (check Meta's docs); the webhook URL and verify token must be registered in Meta's console, a deploy step (phase 12); `FAILED` jobs are kept for inspection and should be purged by the retention job (phase 12).

**Java phase 8: conversation state machine (RN-06..13, RN-32). Status: done.** `./mvnw clean verify`: 473 tests, all passing.
- **Flow** (deterministic, no AI): `IDLE → [AWAITING_NAME] → SELECTING_SERVICE → SELECTING_DAY → SELECTING_SLOT → CONFIRMING → IDLE`, state and message history persisted per customer (`conversation`, `conversation_message`). Lists and buttons for every known step (RN-13); a slot taken meanwhile offers the nearest ones; an expired hold says so and returns to the slots; "change" goes back to the menu; the summary (service, price, date, time, name) and the "payment at the shop" reminder are fixed texts (RN-09, RN-10); off-topic gets a one-liner, and after 2 consecutive misses the fixed menu (RN-12). A conversation idle for 30 minutes starts over.
- **One message at a time per customer** through an in-memory keyed lock (`KeyedLock`); it holds for one instance only. With several instances use an advisory lock or `SKIP LOCKED` on the conversation row.
- **Bug found by the tests, fixed:** "sí pero mejor a las 5" confirmed the appointment because `isYes` matches by prefix. Confirmation now needs a yes or an explicit confirmation AND no hedge (`Interpreter.confirms`). **The same hole exists in the NestJS `backend/`** (not fixed there).
- **Hooks left for later:** the AI call for free text (phase 9), and "my appointments / reschedule / customer cancel" (phase 10; `Interpreter.wantsMyAppointments` is ported and tested).
- **Tests:** interpreter (parsing, yes/no/hedges), formats, message limits for WhatsApp, 39 end-to-end conversation tests, and `daysWithSlots` (one query for the whole range). Two tests were made robust: the queue retry-delay test now compares delays (the database clock under Docker can differ from the JVM's by about a second).

**Java phase 9: AI assistant on Amazon Bedrock (RN-11, RN-12, RN-27..33). Status: done.** `./mvnw clean verify`: 527 tests, all passing. Not yet run against the real Bedrock (needs AWS credentials and a model id).
- **Reused from the reference repo (`bookingai_app`):** Spring AI `ChatClient` with `@Tool` methods, a Spanish system prompt that carries the server-side state every turn, and "the backend, not the model, holds the state". **Changed:** DeepSeek's own API became Amazon Bedrock Converse; the tools are built per turn and hold the customer (no phone or customer id parameter, RN-28); there is no confirm tool; an output guard and a token budget were added.
- **Turning it on:** the `ai` profile (`SPRING_PROFILES_ACTIVE=prod,ai`) plus `AWS_REGION` and `BEDROCK_MODEL_ID`. Off by default: no model bean, no AWS lookup. Credentials come from the AWS default chain, so in AWS the IAM role of the task needs `bedrock:InvokeModel` on that model. The model must support **tool use** in the Converse API: check it in the Bedrock console (a reasoning model also spends output tokens thinking, and `max-tokens` is 400).
- **Where it runs:** only for free text the rules cannot read at the service, day and slot steps. Never for the greeting, buttons and lists, the name step, or the confirmation step. The model can: read the catalog, read free slots, **hold one slot**. If it holds one, the backend writes the summary and the customer confirms with a button (RN-09). If it only answers, the checked text goes before the same question and the flow continues. Anything else falls back to the fixed rules (one-line reminder, then the menu after two misses).
- **Safety:** the guard drops text that gives a price or time no tool returned (also "a las 5" and "4:30" without am/pm), claims a booking is done, shows a duration, link, email or long number, or mentions instructions or the blacklist. History and text are redacted (name, phone-like numbers, email, links) before they leave. The model has a timeout (20 s); if the turn gives up, a late `hold_slot` does nothing and a hold already made is released. A daily token budget (200 000) switches the model off for the day; usage is stored in `ai_usage`.
- **Not done:** real-model evals (greeting, busy slot, off-topic, prompt injection) need credentials and run apart from the suite; "my appointments / reschedule / cancel" by AI waits for phase 10; no per-customer rate limit on AI calls beyond the existing message limit.

**Java phase 10: my appointments, cancel and reschedule by the customer (RN-35, RN-36, RN-37). Status: done.** `./mvnw clean verify`: 564 tests, all passing.
- **Entry points:** the text "mis citas", "reprogramar", "cancelar mi cita"... or the row "Mis citas", which the menu shows only to a customer with an upcoming confirmed appointment. Three new conversation steps (migration V8): `MY_APPOINTMENTS` (list, at most 9), `APPOINTMENT_ACTION` (reschedule / cancel / back), `CANCEL_CONFIRMING`. The chosen appointment id travels in `reschedule_appointment_id`. Only the customer's own appointments can be reached: a forged id looks "not active" (RN-28).
- **Cancel (RN-35, RN-37):** asks yes/no first (a typed yes counts, a hedged "sí pero..." does not); `BookingService.cancelByCustomer` enforces the cut-off (`cancellation_min_hours`, 2 h by default); the slot is free at once. Closer than the cut-off the customer is sent to the shop, and only the admin's `cancel` works.
- **Reschedule (RN-36):** same service. The new time is held first and the old appointment stays `CONFIRMED`; when the customer confirms, `BookingService.reschedule` confirms the new one and cancels the old one in one transaction (if the shop cancelled the old one meanwhile, nothing is confirmed and the hold is released). The appointment being moved does not count against the limit of 2, and its own time is not offered again. Abandoning the move (Cancel, "no", menu, 30 minutes of silence) leaves the original untouched.
- **AI:** not used while managing appointments or moving one; the system prompt now says "mis citas" is how the customer does it.
- **Not done:** the admin is not told when a customer cancels or moves (no notification channel yet); the new time of a move is held for the normal hold time (5 minutes), after which the customer starts the move again.

**Java phase 11: admin agenda API (RN-51). Status: done.** `./mvnw clean verify`: 582 tests, all passing (18 new in `AdminApiTest`). No migration.
- **ADMIN (and SUPERADMIN, who inherits):** `GET /admin/agenda?from=yyyy-MM-dd[&to=][&includeInactive=true]` (one day, a week, up to 31 days, in the shop time zone; each day has its hours, null if closed, appointments with the agreed price and duration and the customer's name and phone, manual blocks, and counts per status). Default shows confirmed, completed, no-show and unexpired holds; cancelled and expired only with `includeInactive`. Three queries however many days (hours, appointments, blocks), plus the user lookup every request does; a test checks a week and a month cost the same. `GET /admin/appointments/{id}`, `POST .../complete`, `.../no-show` (only once started; 409 before), `.../cancel` (no cut-off, slot free at once, a repeat is 409, unknown id 404). `GET /admin/customers?limit&cursor&q` (keyset by phone, `q` = part of name or phone with `%` `_` taken literally, appointment counts per status, `blocked` flag, never the reason; three queries per page) and `GET /admin/customers/{id}` with the latest 20 appointments. `POST /admin/time-blocks` now also returns `affectedAppointments`; the block is created anyway.
- **SUPERADMIN only** (`/admin/system/**`, the ADMIN gets 403): `audit/auth` (filters `event`, `userId`) and `audit/blacklist` (filter `action`), newest first, keyset on (time, id) with the microseconds Postgres stores (a test uses five rows with the same timestamp); `ai-usage?days=14` (tokens and calls per day and model, last 24 hours against the daily budget); `health` (database, jobs per queue and status, WhatsApp configured, AI on and model; no secret).
- **Limits, on purpose:** cancelling for a customer sends no WhatsApp message (outside the 24-hour window Meta needs an approved template), so the admin sees the phone and contacts them; admin actions on appointments are not audited yet; not run against a real panel, only the API tests.

**Java phase 12: hardening and release. Status: code and documents done; the real-service checks are still to do (see "Not done").** `./mvnw clean verify`: 596 tests, all passing.
- **Privacy (LFPDPPP):** nightly `RetentionJob` (03:15 Mexico City) deletes processed message ids (14 d), failed jobs (30 d), chat history (90 d), login records (365 d) and anonymizes customers silent for 730 days (all in `app.retention.*`); `POST /admin/customers/{id}/anonymize` erases name, number and chat on request, keeps the appointment history without the name, keeps the blacklist, refuses (409) while an appointment is pending, is repeatable. `docs/privacy_notice_draft.md` describes it for the owner and a lawyer to complete.
- **Proxy:** prod profile reads `X-Forwarded-For` only from trusted private-range proxies (`server.forward-headers-strategy=native`); tested over real HTTP that each client has its own limit and that a spoofed header gains nothing.
- **Release:** `Dockerfile` (JDK 25 build, JRE 25 run, layered jar, non-root, liveness health check) built and started with the prod profile against a real database: healthy, JSON logs, no errors, `/actuator/env` refused. `.github/workflows/backend-java.yml`: `verify` (real PostgreSQL), image build, OSV dependency scan; actions pinned by commit SHA, read-only permissions.
- **Checks:** log-privacy tests (no phone or text in logs, also on failures), a 120-customer webhook burst test, query-count tests already in place for catalog, availability, agenda and customers, `docs/security_review_java.md`, `docs/runbook_java.md` (deploy, rollback, backups, incidents, scaling limits).
- **Bugs found:** retention steps calling each other lost their transaction (self-invocation; fixed with `RetentionStore`); `.properties` parsing ate backslashes in a proxy regex (prod YAML uses `[.]`/`[0-9]`).
- **Not done (needs real accounts):** a run against real Bedrock (model with tool use), Meta (real payloads, a registered webhook) and Supabase (extension rights, pooler); a restore from backup; a load test of staging with signed payloads; the CI workflow has never run (no repository yet); an external penetration test. Known limits to decide: in-memory per-customer lock and rate limits with more than one instance, no audit of admin appointment actions, no message to the customer when the admin cancels.

**Java: tokens in cookies with CSRF (after phase 12). Status: done.** `./mvnw clean verify`: 613 tests, all passing; both modes also run from the built jar with curl. Access and refresh tokens travel in HttpOnly cookies (refresh scoped to `/auth`), CSRF by double submit (`XSRF-TOKEN` cookie + `X-XSRF-TOKEN` header, `GET /auth/csrf`), SameSite/Secure configurable, CORS with credentials opt-in. Profiles: `dev` (default, without CSRF, tokens also in the body for Postman), `dev,csrf` (with CSRF locally), `prod` (with CSRF, Secure). Logout now works from the refresh token alone. Details, client steps and the traps found (a cookie-reading token resolver silently disables CSRF; refresh cookie path vs logout): `docs/auth_cookies_csrf_java.md`. Not tried in a real browser (no panel yet).

**Java: WhatsApp settings from environment variables (after phase 12). Status: done, compiled; tests not run (by request).** Like `bookingai_app`: `WHATSAPP_VERIFY_TOKEN` and `WHATSAPP_APP_SECRET` (required) and `SYSTEM_USER_EMPLOYEE_META` (sending token) are environment variables bound by `WhatsAppProperties` (`whatsapp.webhook.*`) and `WhatsAppCloudProperties` (`whatsapp.cloud.*`), the reference's layout and classes, plus `WHATSAPP_PHONE_NUMBER_ID` (needed in the send URL; the reference repo calls it `WHATSAPP_OTP_PHONE_NUMBER_ID`). The optional settings `APP_WHATSAPP_CLOUD_API_VERSION`, `APP_WHATSAPP_CLOUD_API_BASE_URL` and `APP_WHATSAPP_RATE_LIMIT_PER_MINUTE` were removed too: the Graph version (`v26.0`, as in the reference) and base URL are plain values in `application.yaml` (`whatsapp.cloud.api-version` / `base-url`, not environment variables; change the YAML when Meta retires a version), and the limit of 20 messages per minute per number (RN-26) is a constant in `InboundRateLimiter`. Removed: `ENCRYPTION_KEY`, `CryptoService`, `WhatsAppCredentialsService`, the `/admin/settings/whatsapp` endpoint and its DTOs; migration V9 drops the two `shop_settings` columns. The phase 7 text above about encrypted credentials describes the earlier design.

**Java: AI provider changed from Amazon Bedrock to DeepSeek (after phase 12). Status: done, compiled; tests not run (by request).** The Bedrock starter was replaced by `spring-ai-starter-model-deepseek` (BOM 2.1.0), following `bookingai_app`: `application-ai.yaml` sets `spring.ai.model.chat=deepseek`, `spring.ai.deepseek.api-key=${DEEPSEEK_API_KEY}` and the chat options (model `deepseek-flash`, temperature 0.7, max-tokens 600). Only configuration, the pom and the wiring test changed: `AssistantClient` was already provider-neutral, so the tools, the guard, the redaction and the token budget are untouched. Run with `-Dspring-boot.run.profiles=dev,ai`. The phase 9 text above that says Bedrock describes the earlier choice. Not run against the real DeepSeek API yet.

**Java: three config files instead of five profiles (after phase 12). Status: done, compiled; tests not run (by request).** The `ai` and `csrf` profiles were removed: `application.yaml` (base), `application-dev.yaml` (CSRF off by default, local database, dev users) and `application-prod.yaml` (CSRF on, Secure cookies, proxy trust, plus pool, batch and graceful-shutdown tuning) remain, and `application-test.yaml` lives with the tests. The AI provider is fixed to DeepSeek (`spring.ai.model.chat: deepseek`, `DEEPSEEK_API_KEY` required like in the reference); its only switch is `APP_AI_ENABLED` (default true). (An `APP_AI_PROVIDER` variable existed for a moment and was removed.) In dev, CSRF is tried with `APP_CSRF_ENABLED=true` and `APP_TOKENS_IN_BODY=false` in `.env`. Earlier entries that mention `dev,csrf`, `prod,ai` or `application-ai.yaml` describe the previous layout.

## Phase 12 (NestJS plan, kept for reference): Hardening and release

- Query-count tests on catalog, availability and booking; remove N+1.
- Security pass: dependency audit, secrets scan, review of webhook, auth and tool boundaries.
- Observability and logs without personal data; privacy notice and retention policy (LFPDPPP).
- Production config: Supabase Postgres 17 (separate migration step with a DDL user, minimal runtime user), secrets manager, small instance (256-512 MB) with a fast webhook response.
- Backups, restore test, runbook, load test of the webhook.

## Open decisions

| # | Decision | Notes |
|---|---|---|
| 1 | Auth stack | **Decided:** argon2id (`@node-rs/argon2`, prebuilt binaries, no install script) + `@nestjs/jwt` + own refresh-token rotation on our `users` / `refresh_tokens` tables + a role guard. The first-party `@nestjs/authentication` packages (0.1.x) are not used. RN-48..RN-55 already match. |
| 2 | Drizzle integration | The skills use `@nestjs/drizzle` with `drizzle-orm@rc` (v1). The project has `drizzle-orm 0.45`. Decide whether to move to v1 now (cheap while the code is small). |
| 3 | Linter | Scaffold uses oxlint; `AGENTS.md` names ESLint rules. Choose one and update `AGENTS.md`. |
| 4 | UUIDv7 | Generate in the app (Postgres 17 has no `uuidv7()`). |
| 5 | Cancellation (RN-35..37) | Built with the rule defaults (2 hours, same service); confirm them with the owner. |
| 6 | Human escalation (RN-34) | Still "proposed". |
| 7 | AI provider and model | **Decided:** DeepSeek on AWS Bedrock. Still to choose: the exact model id (V3.x is cheaper and answers directly; R1 is a reasoning model that thinks first and may be slower), and the token budgets. |

