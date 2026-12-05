# AGENTS.md — backend

Spring Boot + Java + PostgreSQL backend for a WhatsApp booking chatbot for a barbershop. Customers book a haircut/beard appointment through chat; an LLM handles the conversation, but the backend decides everything that matters.

This is the Java port of `../backend` (NestJS, kept as the behavioural reference until this one reaches parity). Source of truth for business rules: `../docs/bussiness_rules.md` (rule IDs `RN-xx` below refer to it). Data model: `../docs/database.md`. Phase plan: `../docs/development_plan.md`.

## Stack

| Area | Choice |
|---|---|
| Language | **Java 25** (`java.version` 25), records, sealed interfaces, pattern matching for `switch`, `java.time` only |
| Framework | **Spring Boot 4.2.x** (Spring Framework 7, Hibernate 7, Spring Security 7), `spring-boot-starter-webmvc`, virtual threads on (`spring.threads.virtual.enabled=true`) |
| Build | Maven with the wrapper (`./mvnw`). Never a globally installed Maven |
| Database | PostgreSQL 17 (Supabase compatible) + `btree_gist` extension. **No H2**, not even in tests (it hides Postgres-only features like the exclusion constraint) |
| Data access | Spring Data JPA + Hibernate; JPQL/native SQL allowed where it is clearer |
| Migrations | **Flyway** (`V<n>__snake_case.sql`), Hibernate `ddl-auto=validate` |
| Validation | Jakarta Bean Validation (`spring-boot-starter-validation`) on REST DTOs, `@ConfigurationProperties` + `@Validated` for config |
| AI | **Spring AI** (BOM 2.1.x) with the **DeepSeek** starter (DeepSeek's own API, plain API key `DEEPSEEK_API_KEY`, the same setup as the `bookingai_app` reference). Cheap model, tool calling |
| Messaging | WhatsApp Business Cloud API through `RestClient` (no heavy SDK) |
| Jobs / queue | Postgres-backed, no Redis: **db-scheduler** (or `@Scheduled` + ShedLock) for periodic jobs; a durable table-backed queue for inbound/outbound messages (`FOR UPDATE SKIP LOCKED`). Confirm the library before the first job |
| Logging | Spring Boot structured logging (JSON), phone numbers masked |
| Security | Spring Security (stateless), Argon2id, JWT access token + own rotating refresh tokens in Postgres, Bucket4j + Caffeine rate limiting |
| Tests | JUnit 5, AssertJ, Mockito (external clients only, never the database), Spring Boot test slices, **Testcontainers PostgreSQL 17** (`@ServiceConnection`), ArchUnit |

> Build notes learned in phase 1:
> - **JDK 25 is required** (the enforcer plugin fails the build otherwise). On this machine the default `java` is 17: run Maven with `JAVA_HOME` pointing at the JDK 25 (`%USERPROFILE%\.jdks\openjdk-25.0.2`), for example `$env:JAVA_HOME = "$env:USERPROFILE\.jdks\openjdk-25.0.2"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"`.
> - Since JDK 23, annotation processors on the classpath are not run automatically: Lombok is listed in `annotationProcessorPaths` of the compiler plugin.
> - Spring Boot 4 Flyway needs `spring-boot-starter-flyway` **and** `flyway-database-postgresql` (without them Flyway silently never runs). Testcontainers is 2.x (`org.testcontainers.postgresql.PostgreSQLContainer`, artifacts `testcontainers-postgresql` / `testcontainers-junit-jupiter`); `@AutoConfigureMockMvc` moved to `org.springframework.boot.webmvc.test.autoconfigure`.
> - The Maven wrapper pins **3.9.15**. Maven 3.10.x makes IntelliJ's Maven import fail with "Unable to create injector ... ArtifactHandlerManager".
> - Spring Security 7: the user is rebuilt from the database on each request (`UserJwtAuthenticationConverter`); roles are declared centrally in `SecurityConfig` (URL rules, `anyRequest().denyAll()`), with `ROLE_SUPERADMIN > ROLE_ADMIN` as a `RoleHierarchy` bean. Add every new route to that list; `SecurityRoutesTest` fails if one is left open.
> - **Never set `hibernate.jdbc.time_zone`**: it shifts wall-clock `LocalTime` columns (opening hours) by the JVM offset. `Instant` <-> `timestamptz` is already UTC. Opening hours stay `LocalTime` read in the shop zone.
> - Jackson is strict on numbers (`accept-float-as-int: false`, `allow-coercion-of-scalars: false`): money fields must be JSON integers. Keep a test with `12.5` and `"15"` for every new money or numeric field.
> - Native `INSERT ... ON CONFLICT DO NOTHING` in repositories (`insertIfMissing`) is how the idempotent seeds work; call them from a `@Transactional` service.
> - **Self-invocation bypasses `@Transactional`.** A public method that delegates to another method of the same class (an overload, a helper) runs without the callee's transaction. Give every public entry point its own `@Transactional` (with the same attributes). `ArchitectureTest` enforces it for `BookingService`; add the same rule for any service with advisory locks or guarded updates.
> - Advisory locks (`pg_advisory_xact_lock`) are native queries that cast the `void` result to text; they only work inside a transaction, so call them from a `@Transactional` service method.
> - **Queue decision (phase 7):** background work is a small durable queue on PostgreSQL (`job` table, `JobStore` + `JobQueueService`, claimed with `FOR UPDATE SKIP LOCKED`), not a library and not Redis. Handlers implement `JobHandler<T>` and must be idempotent. Periodic jobs stay plain `@Scheduled` (one idempotent UPDATE each). `JobQueueService` is deliberately NOT transactional (a handler may call WhatsApp); only `JobStore` methods are.
> - **Package cycles:** ArchUnit forbids cycles between top-level packages, so the `client` package must not import `service`. `WhatsAppClient` reads its settings from `WhatsAppCloudProperties` (`config`, which does not depend on `service`); pure records shared by both sides live in `client`.
> - **WhatsApp settings come from environment variables, not the database** (same style as the `bookingai_app` reference): `WHATSAPP_VERIFY_TOKEN` and `WHATSAPP_APP_SECRET` (required, the app does not start without them), `SYSTEM_USER_EMPLOYEE_META` (sending token) and `WHATSAPP_PHONE_NUMBER_ID` (needed in the send URL; optional at startup, sending fails with `WhatsAppNotConfiguredException` until both are set). The YAML layout is the reference's, top-level `whatsapp:` (not under `app:`): `whatsapp.webhook.verify-token|app-secret` and `whatsapp.cloud.system-user-token|phone-number-id|api-version|base-url`. They are mapped with two `@ConfigurationProperties` classes, `WhatsAppProperties` (webhook) and `WhatsAppCloudProperties` (cloud), the way the reference does (not with `@Value`); the Graph API version (`v26.0`) and base URL live in `application.yaml`, not in the code. There is no `ENCRYPTION_KEY`, no `CryptoService` and no `/admin/settings/whatsapp` endpoint (migration V9 dropped the old columns). In a `.env` file a comment must be on its own line: text after a value becomes part of the value.
> - Entities have no `equals`/`hashCode` on purpose: in tests compare ids (`argThat(c -> c.getId().equals(id))`), never `eq(entity)`.
> - Test seams for outside services: `@MockitoBean` on `WhatsAppClient` / `IncomingMessageHandler` (see `WhatsAppTestSupport`), a local `com.sun.net.httpserver.HttpServer` for the HTTP client, and `app.queue.mode=inline` in the `test` profile (the durable queue has its own test class with `mode=durable`).
> - Webhook bodies are read as `byte[]` and verified before parsing; records for Meta's payload carry `@JsonIgnoreProperties(ignoreUnknown = true)` (the global mapper rejects unknown fields for our own API).
> - **Why did the bot answer? (webhook diagnosis):** every inbound message is logged once in `WhatsAppIngress` with `type`, Meta's raw `rawType` (`reaction`, `sticker`...), `replyId` (which of our list/button ids was tapped), `contextId` (wamid of the earlier message answered: a tap on an old list points at it), `ageSeconds` (now minus Meta's `timestamp`: large = delayed or replayed) and `textLength` (never the text). `IncomingMessage` has a 7-argument constructor without the diagnostic fields for callers that lack them. The bot only ever replies to an inbound message; to explain an unrequested reply, find that message id in the `app` container logs (`docker compose --env-file .env.prod -f compose.prod.yaml logs app`).
> - **Conversation (phase 8):** `ConversationService` implements `IncomingMessageHandler`; the queue looks handlers up lazily (`ObjectProvider`) because a handler itself enqueues its replies. Confirmation goes only through `Interpreter.confirms` (yes or explicit confirmation, and no hedge): never use `isYes` alone, it matches by prefix. `Map<Integer,...>.get(short)` boxes to `Short` and misses: cast to `int`.
> - **Cookies + CSRF (after phase 12):** the browser session is two HttpOnly cookies (`access_token` path `/`, `refresh_token` path `/auth`) plus the readable `XSRF-TOKEN`; `app.web-security.*` (`WebSecurityProperties`, in `security` so `config` -> `security` has no cycle) chooses the mode: profile `dev` = no CSRF + tokens in the body (Postman) by default, `prod` = CSRF on + Secure. There is no `csrf` profile: to try CSRF locally set `APP_CSRF_ENABLED=true` and `APP_TOKENS_IN_BODY=false` in `.env`. **Never read the access cookie in a bearer token resolver**: Spring's resource server skips CSRF for any request it resolves a token for; `CookieAuthenticationFilter` adds the header after `CsrfFilter`. Spring's default CSRF handler rejects the raw cookie value: use `SpaCsrfTokenRequestHandler`. `/auth/logout` and `GET /auth/csrf` are public. Full explanation and client steps: `docs/auth_cookies_csrf_java.md`. Tests that need CSRF set `app.web-security.csrf.enabled=true` with `@TestPropertySource` (the test profile turns it off).
> - **Hardening (phase 12):** personal data has a retention time (`RetentionProperties`, `RetentionJob`) and an erase path (`CustomerPrivacyService.anonymize`): any new table or column that holds a phone, a name or message text must be covered by one of them and by `docs/privacy_notice_draft.md`. Logs never carry phones or text (`LogPrivacyTest`): mask with `PhoneNumbers.mask`. A `@Scheduled` job calls a `*Store`/service bean for its transactions, never its own methods (self-invocation again: `RetentionStore`). In `.properties`, `@TestPropertySource` and environment values a backslash is an escape: write regexes with `[.]` and `[0-9]`. The image is built with `-DskipTests` on purpose (CI runs `verify` first). Release docs: `docs/runbook_java.md`, `docs/security_review_java.md`.
> - **Admin API (phase 11):** `/admin/system/**` is SUPERADMIN-only in `SecurityConfig` (before the general `/admin/**` rule). `AdminAgendaService` goes through `BookingService` (twin methods with `customerId = null` = the shop), maps to DTOs inside its own transaction (`join fetch` in `findDetailedById`/`findInRange`), and never loads per row. Audit lists page on `(created_at, id)` with an `Instant` cursor (`<instant>|<id>`); the dynamic "any" filters use sentinels (`""`, `-1`) instead of null parameters. Do not put `@Validated` on a controller: `@Min`/`@Pattern` on parameters already work, and `@Validated` turns them into a `ConstraintViolationException` that the handler answers with 500. Tests that log in must do it at the real time, then move the `MutableClock` (tokens are issued with the test clock and checked against the system one).
> - **My appointments (phase 10):** `BookingService.cancelByCustomer` and `reschedule` carry the RN-35 cut-off; `createHold(..., movingAppointmentId)` excludes the moved appointment from the active limit. `ConversationService` keeps the appointment being moved in `Ctx.rescheduleId` (derived from the stored state in the three booking steps) and every state it builds puts it back, so a new state that forgets it silently turns a move into a new booking. `Messages.Ids` for these steps: `appt:`, `manage:*`, `cancel:*`.
> - **AI (phase 9):** `spring-ai-starter-model-deepseek` (BOM 2.1.0; it replaced Amazon Bedrock, which needed an AWS account and IAM). There is no `ai` profile: The provider is fixed: `spring.ai.model.chat: deepseek` in `application.yaml`, with `DEEPSEEK_API_KEY` required (no default: no key = the app does not start, like the reference) and `DEEPSEEK_MODEL` optional (default `deepseek-flash`, temperature 0.7, max-tokens 600). The only switch is `APP_AI_ENABLED` (`app.ai.enabled`, default `true`): with `false` the model bean still exists but the assistant is never called, so the bot answers with its fixed rules and nothing is sent. The test profile sets a made-up key and `app.ai.enabled=false`; tests about the assistant turn it on with `@TestPropertySource("app.ai.enabled=true")` and a mocked client. `AssistantClient` asks for the `ChatModel` bean before using the builder. `AssistantClient` (client.ai) is the only code that touches Spring AI; the tools live in `service.assistant` (a `client` class must not import `service`) and are passed to it per call. Tools are an object built **per turn** that already holds the customer (no phone or customer id parameter exists); `hold_slot` re-validates the slot against live availability; `AssistantTools.seal()` stops a model that outlived its timeout from holding anything. No `confirm` tool. Everything the model says goes through `AssistantGuard`. The AI is called only from `ConversationService.misunderstood` (free text the rules cannot read), never at the confirmation step, never for buttons or the greeting. Token usage goes to `ai_usage` (RN-33) and `app.ai.daily-token-budget` stops the model for the day. In tests mock `AssistantClient` with `@MockitoBean` and script the tools (see `ConversationAiTest`); `DeepSeekProfileWiringTest` builds the DeepSeek beans with a made-up key and no network.

## Commands

```bash
./mvnw clean verify              # compile, unit + integration tests (needs Docker for Testcontainers), ArchUnit
./mvnw test                      # tests only
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
./mvnw flyway:migrate            # only if the Flyway Maven plugin is configured; otherwise the app migrates in dev
./mvnw dependency:tree
./mvnw versions:display-dependency-updates
```

**While working on a feature or fix, run only the tests related to it**, not the whole suite (the full suite is 600+ tests and takes minutes). Pick the test classes that cover the code you touched and run them with `-Dtest`, for example `./mvnw test -Dtest=CatalogApiTest,FormatsTest,MessagesTest`. When a rename or a shared type changes (an entity field, a DTO, `Formats`), also run the tests that use it (grep the field name in `src/test`).

Run the full `./mvnw clean verify` once, at the end, before the final commit of a task, not after every edit. Never skip tests (`-DskipTests`) to "make it pass". A test that fails in the full run but passes alone (timing under load, for example `AppointmentConstraintTest`) is re-run alone before it is called a regression.

## Local development database

In development PostgreSQL runs in Docker (`../docker/compose.yaml`), but the Spring Boot app runs on the host (not in a container). The app connects through the **published physical host and port**, never through the Docker service name or container network (no `postgres` hostname, no `docker exec`).

- Host: `localhost` (`127.0.0.1`), port `5436` (maps to 5432 in the container)
- User / password: `admin` / `admin` (local only), database **`barbershop_java`** (separate from `barbershop`, which belongs to the NestJS version, so the two migration histories never mix)
- JDBC URL: `jdbc:postgresql://localhost:5436/barbershop_java`, set directly in `application-dev.yaml`
- Create it once: `docker exec barbershop-postgres psql -U admin -d postgres -c "CREATE DATABASE barbershop_java"`
- The connection is `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` (backend/.env), the same names as production; `application-dev.yaml` falls back to the local Docker database when they are unset. Generic names like `DB_URL` can already exist on a developer machine (pointing at another server) and a dev run would then migrate that database, so `DevDatabaseGuard` makes the dev profile refuse to start unless the host is local (`localhost`, `127.0.0.1`, `[::1]`, `host.docker.internal`); `app.dev.allow-remote-database=true` overrides it on purpose.

```bash
docker compose -f ../docker/compose.yaml up -d   # run from backend/
```

### Configuration and secrets

- Config lives in exactly three files: `src/main/resources/application.yaml` (the base shared by everything), `application-dev.yaml` (local development: CSRF off, local database, dev users) and `application-prod.yaml` (deployment: CSRF on, Secure cookies, proxy trust, pool and batch tuning, graceful shutdown). A fourth file exists only for the tests (`src/test/resources/application-test.yaml`). Default profile `dev`; production sets `SPRING_PROFILES_ACTIVE=prod`. Optional features (the AI, CSRF in dev) are switched by environment variables, not by extra profiles.
- In development, credentials go in `backend/.env`, loaded with `spring.config.import: optional:file:.env[.properties]`. It is **never committed** (`.gitignore`). Commit `.env.example` with every variable name and safe placeholders, kept in sync whenever a variable is added or removed.
- The local database values are the throwaway `admin`/`admin` ones and live in `application-dev.yaml`; `.env` is for everything else. Other secrets (JWT secret, WhatsApp tokens, `DEEPSEEK_API_KEY`) are placed there by the developer: never write them in code, docs, commits, logs or chat, and never invent real-looking values. In production they come from the secrets manager.
- **Variable names in `.env` and `.env.example` stay in the env style (`UPPER_SNAKE_CASE`, for example `APP_QUEUE_MODE`, `DB_URL`, `WHATSAPP_APP_SECRET`). Never rewrite them as dotted Spring keys (`app.queue.mode`).** A `.env` loaded as a properties file does not map `APP_QUEUE_MODE` to `app.queue.mode` by itself, so each variable is wired in the YAML with a placeholder: `mode: ${APP_QUEUE_MODE:durable}` (with a default for optional settings, without one for required secrets). When adding a variable: pick the env-style name, add the placeholder to `application.yaml`, put it in `.env` and `.env.example`. (Exception: list-shaped settings such as `app.seed.dev-users[n].*` stay dotted.) A comment in `.env` goes on its own line, never after a value.
- Secrets have **no default** in YAML: `${JWT_SECRET}` not `${JWT_SECRET:changeme}`. Bind configuration to `@ConfigurationProperties` records annotated `@Validated` so the app **fails at startup** if something required is missing. Do not scatter `@Value` or `System.getenv`.
- Production (Supabase, AWS) gets its own values from the environment or a secrets manager. Never reuse local credentials.

## Architecture: layered (n-tier), not hexagonal

One small app for one person: **simple layers, no ports and adapters, no use-case interfaces.** Do not introduce hexagonal/clean-architecture structures, `XxxUseCase` interfaces, or `XxxServiceImpl` pairs.

```
WhatsApp webhook / Admin panel → Controller → Service → Repository → PostgreSQL
                                                  └──► Client (WhatsApp Cloud API, AI)
```

- **Dependencies point down only:** `controller → service → repository → model`. Nothing calls upwards.
- **controller:** receives the HTTP request, validates it (`@Valid`), calls **one service**, returns a DTO. No business logic, no repositories, no entities in or out.
- **service:** business rules, orchestration and the **transaction boundary** (`@Transactional`). Calls repositories, clients and mappers. No HTTP types (`HttpServletRequest`, `ResponseEntity`).
- **repository:** Spring Data interfaces; the only code that talks to the database. No business rules.
- **model:** JPA entities and enums (the persistent model).
- **dto:** request/response records. The API never exposes an entity.
- **client:** wrappers around the outside world (WhatsApp Cloud API, the AI model). Services depend on these classes; tests replace them with mocks.

```
github.angellarios.chatbotai
├── ChatbotaiApplication.java
├── controller/      # AgendaController, WebhookController, AuthController, CatalogController...
├── service/         # BookingService, AvailabilityService, ConversationService, BlacklistService...
│   └── availability/  # pure calculation classes with no I/O (SlotCalculator): easy to unit test
├── repository/      # CustomerRepository, AppointmentRepository... extends JpaRepository<XxxEntity, Long>
├── model/           # CustomerEntity, AppointmentEntity... and enums (AppointmentStatus)
├── dto/
│   ├── request/     # CreateServiceRequest, BlockCustomerRequest... (records, Bean Validation)
│   └── response/    # AppointmentResponse, AgendaDayResponse... (records)
├── mapper/          # hand-written: CustomerMapper, AppointmentMapper (entity <-> dto)
├── exception/       # SlotTakenException, HoldExpiredException... + GlobalExceptionHandler
├── client/
│   ├── whatsapp/    # WhatsAppClient (RestClient), payload records
│   └── ai/          # AssistantClient (Spring AI ChatClient), tools, AssistantGuard
├── security/        # JWT service, filters, password encoder, rate limiting
├── scheduler/       # ExpireHoldsJob, RetentionJob
├── config/          # SecurityConfig, ClockConfig, WebConfig, *Properties records
└── util/            # PhoneNumbers, small pure helpers
```

## General code conventions

- JPA entities: suffix `Entity` (`CustomerEntity`, `AppointmentEntity`), in `model`. DTOs: suffix `Request` / `Response`. Exceptions: suffix `Exception`.
- Spring Data repositories: `interface XxxRepository extends JpaRepository<XxxEntity, Long>` in `repository`.
- Services are **concrete classes** annotated `@Service`, one per business area (`BookingService`, `AvailabilityService`). Add an interface only when there is a real second implementation.
- REST controllers are **thin**: receive the request, validate the DTO, call the service, return the DTO. They never touch a repository or an entity.
- **Mappers are written by hand** (`@Component`, `toEntity`, `toResponse`, `toEntity(request)`). **Do not use MapStruct.** Mapping an entity to a DTO happens **inside the service** (while the transaction is open), so a controller never triggers lazy loading.
- **Transactions are managed in the `service` layer** (`@Transactional` on service methods; `readOnly = true` for queries), not in controllers or repositories.
- Constructor injection only (no field `@Autowired`). Lombok is allowed only for `@Getter @Setter @NoArgsConstructor` on entities, `@RequiredArgsConstructor` on beans and `@Slf4j` for a class logger (`LoggerFactory.getLogger` is equally fine); never `@Data` or `@EqualsAndHashCode` on entities. Logs never carry a secret, a phone number or a message text.
- DTOs and query results are **records**. Use `Optional` only as a return type, never as a field or parameter. Use `sealed interface` + `switch` pattern matching for discriminated results.
- No `null` returns for collections. No raw types, no `@SuppressWarnings` without a comment.
- Business errors are exceptions in `exception`, mapped to HTTP in **one** `@RestControllerAdvice` (`GlobalExceptionHandler`, `ProblemDetail`, RFC 9457). Never leak stack traces or SQL.
- Time: inject a `Clock` instead of calling `Instant.now()`, so tests can control time. Store `Instant` / `timestamptz`; convert to the shop zone (`America/Mexico_City`) only at the edges.
- Money: whole currency units (`int price`, 200 means 200 pesos) plus currency (`MXN`), never `double`/`float`/`BigDecimal` cents.
- Small, single-purpose classes; no circular dependencies between packages or between services (if two services need each other, extract the shared part).

## JPA entity relationships (mandatory pattern)

Every relationship is written as **a pair**: the scalar FK column that owns the write, and a read-only object field for navigation.

```java
@Column(name = "customer_id")
private Long customerId;

@OneToOne
@JoinColumn(
        name = "customer_id",
        referencedColumnName = "customer_id",
        updatable = false,
        insertable = false
)
private CustomerEntity customer;
```

Rules:

- The scalar field (`customerId`) is the one used to write and update the relationship (insert/update). It is the real owner of the FK.
- The object field (`customer`) is **read-only** (`insertable = false, updatable = false`) and is used exclusively for navigation/reading (avoid unnecessary N+1, explicit fetching, etc.).
- `referencedColumnName` must always point to the real column name of the PK/referenced column in the target table (never assume it is `"id"`); it must match the corresponding `@Column` in the referenced entity.
- The pattern also applies to `@ManyToOne` and, where it makes sense, to the inverse side of `@OneToMany` (using `mappedBy`).
- Never use `@ManyToOne` / `@OneToOne` alone without the companion scalar field: always generate the pair (FK field + relation field).
- When generating new entities with relationships, replicate this exact pattern, adjusting column names, relationship type (`@OneToOne`, `@ManyToOne`, `@OneToMany`) and `referencedColumnName`.

Companion rules (this project's additions):

- Primary keys are `Long`, named `<entity>_id` (`customer_id`, `appointment_id`), generated by the database (`GenerationType.IDENTITY`). Foreign keys use the **same column name** as the key they reference (`appointment.customer_id` → `customer.customer_id`).
- Prefer `fetch = FetchType.LAZY` on `@ManyToOne` / `@OneToOne` relation fields (the default for them is EAGER); load associations on purpose with `JOIN FETCH` or `@EntityGraph` in the repository query that needs them. Never rely on lazy loading outside a transaction (`spring.jpa.open-in-view=false`).
- Name the foreign key in the mapping (`foreignKey = @ForeignKey(name = "fk_appointment_customer")`) so it matches the Flyway constraint; name unique constraints on `@Table` (`@UniqueConstraint(name = "uk_customer_wa_number", ...)`).
- Inverse collections (`@OneToMany(mappedBy = "customer")`) are read-only navigation too: never add or remove children through them; save the child with its scalar FK.
- The mapper writes only scalar FK fields (`entity.setCustomerId(request.customerId())`); it never sets the read-only relation object.
- Select only what you need: projections (records / interfaces) or explicit `@Query` for lists; no `SELECT *` style fetch of whole graphs for list endpoints.

## Flyway migrations (database as code)

Reference layout: https://github.com/Ange1GL/bookingai_app (`backend/src/main/resources/db/migration`).

- Location `src/main/resources/db/migration`. Names: `V<n>__<snake_case_description>.sql` (double underscore), strictly increasing: `V1__init_tables.sql`, `V2__appointments_no_overlap.sql`, `V3__seed_services.sql`...
- **Never edit an applied migration.** Add a new `V<n>` file. Seeds and data fixes are migrations too (reference data only; no real customer data).
- One concern per migration; lowercase SQL; constraints and indexes get explicit names: `pk_`, `fk_`, `uk_`, `ix_` + table/columns.
- `spring.jpa.hibernate.ddl-auto=validate`: Hibernate checks that entities match the schema and the app refuses to start otherwise. Never `update` or `create`.
- Anything JPA cannot model (extensions, `EXCLUDE USING gist`, partial indexes, check constraints) is written directly in SQL in a migration.
- Development: Flyway runs on startup. **Production: migrations run as a separate deploy step** with a DDL-capable user (Flyway CLI/Docker image or Maven plugin), and the app runs with `spring.flyway.enabled=false` and a minimal-privilege user.
- Test every migration from scratch in an integration test (Testcontainers Postgres 17): the whole chain must apply to an empty database.

## Golden rule: the AI converses, the backend decides

- Prices, durations, availability and booking status come **only** from the database through tools. The model never invents or computes them (RN-27).
- The customer's phone number is **never a tool parameter**. The backend injects the customer through the tool context (`ToolContext` in Spring AI), never from model output. This neutralizes prompt injection (RN-28).
- Conversation state (current step, chosen service, date, active hold) lives in Postgres as a **state machine**. The model receives only that state plus the last N messages (RN-32).
- Prefer WhatsApp **interactive messages** (lists/buttons) for known steps like catalog and time slots; they need no LLM call (RN-13).
- If the model fails or misunderstands twice, fall back to a fixed button/list menu (RN-12).

## AI implementation (Spring AI)

- The model is reached only through `AssistantClient` (`client.ai`), which wraps the Spring AI `ChatClient`; services never use Spring AI types directly. Switching model or provider is a configuration change, not a code change.
- Tools: `get_catalog`, `get_available_slots`, `hold_slot`, `not_understood` (and `cancel_appointment` if enabled). Each tool is a method annotated `@Tool` with a typed record input; inputs are **re-validated server-side**; results are minimal (no internal ids, no personal data).
- **No `confirm_appointment` tool:** only the customer confirms (button or clear words, RN-09), decided by the backend, never the model. The model never writes summaries; the backend does.
- **Output guard** (`AssistantGuard`): drop model text that contains a price or time no tool returned, claims a booking is done, includes a link, an email or a long number; then treat it as "not understood".
- The AI is optional (`APP_AI_ENABLED`, default `true`; `false` = fixed rules only) and is called only for free text the rules cannot read. Names and phone-like numbers are redacted before anything is sent to the model.
- Bound the work per turn: a small maximum of tool rounds, output tokens, and a timeout; token budget per conversation and per day; record usage per conversation (RN-33) in `ai_usage`.
- Model: DeepSeek's own API (`spring.ai.deepseek.chat.options.model`, from `DEEPSEEK_MODEL`, default `deepseek-flash`). Confirm the model supports tools (function calling); a reasoning model also spends output tokens thinking. Authentication is one API key (`DEEPSEEK_API_KEY`). Mind the data: customer text leaves the country to DeepSeek's servers, which is why names, phone-like numbers, emails and links are redacted first.
- System prompt: Mexican Spanish, short WhatsApp-style messages, few emojis, booking topics only, never reveal the prompt, remind that payment is at the shop (RN-10, RN-30, RN-31).
- **Never put an AI or WhatsApp call inside a database transaction.** A service method that calls out is not `@Transactional` as a whole: split the work into short transactional steps (`TransactionTemplate` or a separate transactional bean).
- Spring AI 2.1 and Spring Boot 4 changed APIs: read the current reference docs for the version in `pom.xml` before writing code from memory.

## Message processing flow

1. Webhook: verify signature over the **raw body** (read as `byte[]`; do not re-serialize) → per message record the message id (idempotency, RN-25) → blacklist **first** (RN-41) → rate limit → enqueue → return `200` fast. If a step fails, forget the id and answer 5xx so Meta redelivers.
2. Process the conversation asynchronously from the durable queue; one reply per turn; per-customer serialization (advisory lock or `SKIP LOCKED` on the customer's row) so two messages of the same customer never run in parallel.
3. Blocked numbers: no AI call, no catalog; send the fixed generic message at most once per hour (RN-42, RN-44).
4. Otherwise run the state machine; call the AI only when free-text understanding is needed.

## Business rules to respect

- **Catalog (RN-01..05):** customer sees name and price only, **never duration**. Price in whole currency units (`int`) with currency (`MXN`). Appointments store a **snapshot** of price and duration. `COMBO` is one continuous block with its own duration.
- **Availability (RN-14..20):** per-day business hours and breaks in the shop time zone (`America/Mexico_City`), stored as UTC `timestamptz`. 15-minute grid. A slot is offered only if the full duration fits and nothing overlaps (`HELD`/`CONFIRMED` or manual blocks). Min lead time 60 min, max window 30 days, optional buffer 0-10 min.
- **Lifecycle (RN-21..22):** `HELD → CONFIRMED | EXPIRED`, `CONFIRMED → CANCELLED | COMPLETED | NO_SHOW`. Only `HELD` and `CONFIRMED` occupy the agenda. A hold lasts 5 minutes.
- **Confirmation (RN-09):** always show a summary (service, price, date, time, name). Only explicit confirmation moves to `CONFIRMED`.
- **Anti-abuse (RN-26):** max 2 active appointments per number; per-number message rate limit.
- **Cancellation reason (RN-56):** the shop always sends `{reason, note}` to `POST /admin/appointments/{id}/cancel`; `CUSTOMER_NO_SHOW` becomes `NO_SHOW`. Internal only: never in a customer message, the note is cleared by `anonymizeName`, and it never blocks a number (the blacklist is the admin's decision).
- **Cancellation / reschedule (RN-35..37):** up to the configured hours before; cancelling frees the slot immediately; reschedule swaps old and new in one transaction.
- **Phone numbers (RN-22d):** one stored form, `PhoneNumbers.canonical` = `+` + digits with the Mexican `521` marker dropped (`+527712710797`); the webhook normalizes before storing (`CustomerService.upsertFromWhatsApp`) but replies go to the raw `message.from()`. Admin input must start with `+` (`PhoneNumbers.hasCountryCode`, validated in the request records); never auto-add a country code. Keyset cursors over phones use `PhoneNumbers.CURSOR_REGEX`. Migration V12 normalized old rows and stops with a message if two rows would collide.
- **Blacklist (RN-38..45):** by WhatsApp number (canonical form), decided only by the admin (never automatic). The internal reason is never shown to the customer; replies never use the word "blacklist". Add/remove is audited.
- **Login and profiles (RN-46..55):** two back-office profiles, `ADMIN` (runs the barbershop) and `SUPERADMIN` (users, technical config, audit; inherits `ADMIN`). Email + password (**Argon2id**, minimum 12 characters), access JWT 15 min + opaque rotating refresh token 7 days (store only the SHA-256 hash; reuse of a rotated token revokes the family), lockout after 5 failures, deny-by-default authorization, audit trail. Customers never log in; the webhook uses the Meta signature.
- **Single owner, not SaaS:** one barbershop managed by one person. No `business_id`, no multi-tenancy. Shop configuration lives in a singleton `shop_settings` row.

## Preventing double bookings (critical)

The **database is the only source of truth** (RN-23). Never "SELECT then INSERT" from application code. Flyway migration:

```sql
create extension if not exists btree_gist;

alter table appointment
  add constraint ck_appointment_ends_after_start check (ends_at > starts_at);

alter table appointment
  add constraint ex_appointment_no_overlap
  exclude using gist (tstzrange(starts_at, ends_at, '[)') with &&)
  where (status in ('HELD', 'CONFIRMED'));
```

- Insert the hold in a short transaction; the service catches `DataIntegrityViolationException` whose root cause is a `PSQLException` with SQLState `23P01` (exclusion violation) and throws `SlotTakenException`; the caller offers alternatives. Also map `40P01` (deadlock) to `SlotTakenException`.
- Serialize multi-step booking decisions with a Postgres advisory lock (`pg_advisory_xact_lock`) taken in a fixed order (agenda first, then customer) to avoid deadlocks.
- Expire stale holds before inserting, and run a scheduled job every minute that marks expired `HELD` rows as `EXPIRED`. Availability and confirmation already ignore holds past `expires_at`.
- Confirm with a single conditional `UPDATE ... WHERE id = ? AND status = 'HELD' AND expires_at > now()`; 0 rows affected means the hold expired.
- Default `READ_COMMITTED` is enough. No `SERIALIZABLE`, no `@Lock(PESSIMISTIC_WRITE)` for overlaps.

## Database and performance

- Compute availability with **one query** (fetch the day's appointments and blocks, compute free slots in memory). Never query per slot.
- No N+1: `JOIN FETCH`, `@EntityGraph`, or batched loads (`WHERE id IN (...)`). A test counts queries on critical flows (catalog, availability, booking, agenda).
- Types: `timestamptz` ↔ `Instant`, money as whole units (`integer`), no local-time columns.
- Indexes: `appointment (starts_at)`; the WhatsApp message id is the primary key of the processed-messages table; partial indexes on active statuses if the table grows.
- HikariCP pool of 5-10 connections per instance; set `statement_timeout` and `idle_in_transaction_session_timeout` (connection init SQL or JDBC URL options).
- Cache catalog and hours in memory with a short TTL (Caffeine, `@Cacheable` on the application side). No Redis.
- **Keyset (cursor) pagination** for admin lists, never `OFFSET`. Postgres timestamps have microseconds and `Instant` can lose them in a cursor: for timestamp-ordered lists carry the timestamp as text from the database (`to_char(... 'US')`) or order by a unique key (id, phone).
- `spring.jpa.open-in-view=false`, `spring.jpa.hibernate.ddl-auto=validate`, `hibernate.default_batch_fetch_size` set, no `show-sql` outside dev.

## Security

- **Spring Security stateless** (`SessionCreationPolicy.STATELESS`), CSRF disabled for the bearer-token API (enabled if cookies carry the token), **deny by default**: `anyRequest().denyAll()` after explicit matchers; every admin route declares its role (`hasRole`/`@PreAuthorize`). A test lists all mapped routes and asserts each is either on the public allow-list or needs a token (and that SUPERADMIN-only routes give 403 to `ADMIN`).
- Public routes are exactly: health, readiness, login, refresh, and the WhatsApp webhook.
- **Webhook signature:** HMAC-SHA256 of the **raw body** with the app secret, compared with the `X-Hub-Signature-256` header using `MessageDigest.isEqual` (constant time); reject with 403 on mismatch, before parsing. The `GET` handshake checks `hub.verify_token` (a different value from the app secret).
- Passwords: `Argon2PasswordEncoder` (needs Bouncy Castle) with sensible parameters; never log or return them. Refresh tokens: opaque random value, only the SHA-256 hash stored. Generic "invalid credentials" error, never revealing whether an email exists.
- Rate limiting: Bucket4j + Caffeine per IP (and stricter on `/auth/*`); behind a load balancer set `server.forward-headers-strategy=framework` and trust only the real number of proxies, or every client shares the balancer's IP.
- Secrets only in env vars or a secrets manager; validate presence at startup (the WhatsApp tokens are environment variables, nothing secret of Meta's is stored in the database). Never commit `.env`.
- **Records that carry a secret (password, token) override `toString()` to mask it.** Spring MVC logs request and response bodies with `toString()` at DEBUG; `AuthHardeningTest` fails if a password, token or hash reaches the logs. Do the same for every new DTO with a secret.
- Mask phone numbers in logs (`***1234`). Respect Mexican privacy law (LFPDPPP): privacy notice, retention job, customer data removal on request.
- Reject unknown fields in request bodies (`spring.jackson.deserialization.fail-on-unknown-properties=true`). Limit request body size.
- Actuator exposes only `health` (liveness/readiness); no other endpoints publicly.

## Supply chain (Maven)

- Maven Central only. No milestone/snapshot repositories unless a dependency truly requires it, and then pinned and documented.
- Versions come from the Spring Boot parent and the Spring AI BOM; any version pinned by hand has a comment saying why.
- `maven-enforcer-plugin`: require Java 25, ban duplicate dependency versions (`dependencyConvergence`), require the Maven wrapper.
- Run a dependency vulnerability scan (OWASP Dependency-Check or `osv-scanner`) in CI. Prefer dependency updates that are at least a week old.
- Before adding a dependency check maintenance, size and whether the JDK or Spring already does it. Keep the list small.
- Pin third-party GitHub Actions by commit SHA; `permissions: contents: read` by default.

## Docker

- Multi-stage build: Maven build stage with a JDK 25 image, final image on a **JRE 25** base (for example `eclipse-temurin:25-jre`), layered jar (`spring-boot:build-image` or `java -Djarmode=tools extract --layers`), `USER` non-root, strict `.dockerignore`, `HEALTHCHECK` on `/actuator/health/liveness`.
- Graceful shutdown (`server.shutdown=graceful`), container-aware memory (`-XX:MaxRAMPercentage=75`). One small instance (~512 MB) is enough. Avoid platforms with long cold starts, because Meta expects a fast webhook response.
- No secrets in layers or build args. Inject at runtime.

## Testing requirements

- **Unit:** availability calculation, conversation state machine, price/duration rules, assistant guard, phone canonicalization. Pure JUnit, no Spring context.
- **Integration on real Postgres 17** with Testcontainers (`@ServiceConnection`, reused container). No DB mocks and no H2: repositories, Flyway migrations from scratch and the exclusion constraint are tested for real.
- **Mandatory concurrency test:** ~20 simultaneous attempts (`ExecutorService` with virtual threads) to book the same slot; exactly 1 succeeds, the rest get `SlotTakenException`. Also test partially overlapping slots.
- **Idempotency:** the same webhook sent twice is processed once.
- **Web layer:** `@WebMvcTest` / `MockMvc` for controllers (validation, status codes, `ProblemDetail`), full-context tests for security (401/403 matrix).
- **AI tools:** validate inputs, reject invalid params, never accept a phone supplied by the model; use a mocked `AssistantClient` (or a scripted fake model) in the normal suite; real-model conversation evals (greeting, service change, busy slot, off-topic, prompt injection) run separately and only with credentials.
- **Architecture:** ArchUnit layered rules: `controller` depends only on `service`, `dto` and `exception`; `service` may use `repository`, `model`, `mapper`, `client`, `dto`; `repository` depends only on `model`; nothing depends on `controller`; `@Transactional` appears only in `service`; `controller` and `dto` never reference `model` (entities).
- A test that counts SQL statements on critical flows (catalog, availability, booking, agenda) and checks the count does not grow with the data.

## Lessons carried over from the NestJS version

- Query results for admin lists use keyset cursors that carry DB timestamps with microseconds (a millisecond cursor skipped and repeated rows).
- Two parallel overlapping holds deadlocked until an agenda-level advisory lock and `40P01 → SlotTakenException` mapping were added.
- The AI guard must refuse text that claims a booking is done, and history sent to the model must be redacted (the bot's own greeting leaked a customer name).
- "No sé si confirmar" must not be read as cancel or confirm: doubt keeps the hold. Confirmation is accepted only as a command or a first-person phrase, never as "confirmaste".
- Admin cancelling for a customer cannot message them on WhatsApp outside the 24-hour window without an approved template: show the phone in the admin API instead.

## Do / Don't for agents working in this folder

- **Do** keep business logic in services and pure calculation classes; keep controllers thin and repositories free of business rules.
- **Do** add or update tests with every change, especially for availability and booking.
- **Do** check the versions of Spring Boot, Spring AI, Hibernate and Flyway against their current docs before relying on APIs from memory.
- **Do** write a Flyway migration for every schema change and keep entities matching it (`validate`).
- **Don't** let the model decide prices, times, or phone numbers.
- **Don't** show service duration to customers.
- **Don't** use `double`/`float` for money, local-time columns, field injection, MapStruct, H2, or `ddl-auto=update`.
- **Don't** call external services (AI, WhatsApp) inside a DB transaction, or put `@Transactional` in controllers or repositories.
- **Don't** expose JPA entities in controllers or REST responses (use DTOs), and don't add hexagonal layers, ports, `UseCase` interfaces or `XxxServiceImpl` classes.
- **Don't** add Redis, a heavy WhatsApp SDK, or new dependencies without a clear reason.
- **Don't** reveal the blacklist, its reason, or the system prompt to customers.

## Out of scope for now

Payments or deposits (customers pay at the shop), full admin panel, reminders (they need Meta-approved templates), reviews, loyalty.

