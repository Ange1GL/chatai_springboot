# Runbook: backend (Spring Boot)

For whoever deploys and operates the WhatsApp booking backend. Written from what the code does today; **the parts marked
"not tested" have not been run against the real service** (no Supabase, AWS or Meta account was used while building).

## 1. What runs

One container (`backend/Dockerfile`, JRE 25, non-root user `app`, ~450 MB image) that serves the webhook, the admin API
and the background worker. One small instance (512 MB to 1 GB) is enough. A second instance is possible with the limits in
section 8. PostgreSQL 17 (Supabase) is the only state. No Redis.

## 2. Configuration (environment variables)

Profile: `SPRING_PROFILES_ACTIVE=prod` (the image sets it). There are only three config files (base, dev, prod). The AI provider is DeepSeek (fixed); it can be
turned off with `APP_AI_ENABLED=false` (the bot then answers with its fixed rules only).

| Variable | Needed | What |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | prod | JDBC URL and a **minimum-privilege** user (no DDL: the app only reads and writes rows) |
| `JWT_ACCESS_SECRET` | prod | 32+ characters: `openssl rand -base64 48`. Changing it logs every admin out (refresh tokens are separate) |
| `WHATSAPP_VERIFY_TOKEN` | always | The string typed in Meta's webhook panel (Meta's GET handshake). The app does not start without it |
| `WHATSAPP_APP_SECRET` | always | Meta > App settings > Basic > App secret. Signs every POST (HMAC-SHA256). The app does not start without it |
| `SYSTEM_USER_EMPLOYEE_META` | to send replies | Permanent token of Meta's system user. Without it (or without the number id) the app starts but replies fail with "not configured" |
| `WHATSAPP_PHONE_NUMBER_ID` | to send replies | Id of the sending number; also makes the webhook ignore messages meant for another number of the same Meta app |
| `DEEPSEEK_API_KEY` | always | The API key from platform.deepseek.com. A plain key: no cloud account, no IAM. The app does not start without it |
| `APP_AI_ENABLED` | optional | `true` (default) or `false` (AI off: fixed rules only, nothing sent to DeepSeek) |
| `DEEPSEEK_MODEL` | optional | Model name, default `deepseek-flash`. It must support tool (function) calling |
| `APP_SEED_SUPERADMIN_EMAIL`, `_PASSWORD`, `_FULL_NAME` | first start only | Creates the first superadmin when none exists (the password must be changed at the first login). Remove afterwards |
| `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` | if the balancer is not in a private range | Regex of the proxies trusted to send `X-Forwarded-For`. The default covers 10/8, 172.16/12, 192.168/16 |
| `APP_AI_DAILY_TOKEN_BUDGET`, `APP_AI_TIMEOUT`, `APP_RETENTION_*` | optional | See `AiProperties` and `RetentionProperties` for the defaults |
| `PORT` | optional | Default 8080 |

The AI needs only the DeepSeek API key (no AWS permissions). Keep it in the secrets manager and inject it into the task. Top up the credit on
platform.deepseek.com; `app.ai.daily-token-budget` caps what the app can spend per day. The model must support tool (function) calling; this
has not been tested against the real DeepSeek API yet. Customer text goes to DeepSeek's servers after redaction: say so in the privacy notice.

The WhatsApp values are environment variables, like in `bookingai_app`: nothing about Meta is stored in the database, so there is no
encryption key to lose and no endpoint to set them. Put them in the secrets manager (AWS SSM Parameter Store or Secrets Manager) and inject
them into the task. To change one, change the variable and restart.

## 3. Deploy

1. **Migrate first, with a DDL user, as its own step.** The app runs with `spring.flyway.enabled=false` in prod. Use the Flyway CLI
   or its Docker image against `backend/src/main/resources/db/migration` (V1 to V11 today). For a single-server deploy (Lightsail) `docker/compose.prod.yaml` does this step for you, see `docker/PROD_LIGHTSAIL.txt`:
   `docker run --rm -v <path>/db/migration:/flyway/sql flyway/flyway -url=<jdbc> -user=<ddl user> -password=<...> migrate`.
   Migrations only ever add (never edit an applied one), so the previous version of the app keeps working while they run.
   Requires the `btree_gist` extension (`create extension` is in V5: the DDL user needs the right to create it; on Supabase enable it in the dashboard).
2. Start the new container. The app refuses to start if a required variable is missing or the schema does not match the entities.
3. Check: `GET /actuator/health/readiness` is `UP`; log in to the admin API; `GET /admin/system/health` (superadmin) shows `database: true`.
4. In Meta's console: callback URL `https://<host>/webhooks/whatsapp`, the verify token set in step 2 of the WhatsApp settings, subscribe to `messages`.
   Send yourself a message and watch the reply.

**Rollback:** start the previous image. Because migrations are additive it works against the new schema. Do not run a down migration.

## 4. Health and what to watch

- Container/ALB health: `GET /actuator/health/liveness` and `/readiness` (the only public actuator routes).
- `GET /admin/system/health` (superadmin): database, jobs per queue and status, WhatsApp configured, AI on.
  **A growing `FAILED` count in `whatsapp-send` or `whatsapp-incoming` is the main alarm**: customers are not getting replies.
- Logs are JSON (ECS format) on stdout, without phone numbers or message text (`LogPrivacyTest` guards this).
  Alert on `"level":"ERROR"`, and on `Retention step ... failed`.
- `GET /admin/system/ai-usage` for the cost of the AI; `app.ai.daily-token-budget` switches the model off for the day when spent.

## 5. Backups and restore

- Supabase: enable **point-in-time recovery** (paid plans) or take a daily logical dump: `pg_dump --format=custom --no-owner <url> > shop-YYYYMMDD.dump`
  and keep 14 days in a bucket in another account. The dump holds personal data (phones, names): encrypt the bucket and apply the same retention rules.
- **Restore test (do it once before launch, then every quarter; not tested here):** create an empty Postgres 17, enable `btree_gist`,
  `pg_restore --no-owner -d <new> shop.dump`, start the app against it with the prod profile, check `/actuator/health/readiness` and the agenda for tomorrow.
  Write the time it took here.
- The backup holds no WhatsApp secret (they are environment variables). Keep those, and `JWT_ACCESS_SECRET`, in the secrets manager.

## 6. Routine incidents

| Symptom | Likely cause | Action |
|---|---|---|
| No replies at all | WhatsApp token expired or revoked | Put the new `SYSTEM_USER_EMPLOYEE_META` in the secrets manager and restart the app. Failed jobs are kept 30 days; they are not retried after FAILED, ask customers to write again |
| `FAILED` jobs in `whatsapp-send` | Meta error (24-hour window, template, number) | Look at `last_error` in the `job` table (it holds Meta's reason and code, never the token) |
| Webhook answers 403 to Meta | Wrong app secret, or Meta's signature not matching | Check `WHATSAPP_APP_SECRET` and `WHATSAPP_VERIFY_TOKEN` match Meta's panel; check the callback is the production URL |
| Bot answers with the fixed menu only | AI off, over budget, or the model failing | `GET /admin/system/health` (`aiEnabled`), `/ai-usage`; logs `The AI call failed` / `daily AI token budget`. The booking flow works without the AI |
| Everyone shares one IP in the rate limiter | Balancer not trusted | Set `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` to match the balancer's address range |
| Customer asks to be forgotten | LFPDPPP request | `POST /admin/customers/{id}/anonymize` (cancel their appointments first if the answer is 409) |
| Admin cancelled an appointment | The customer is NOT told by the system | Call or write them from the phone shown in the agenda |

## 7. Data retention (automatic, nightly 03:15 Mexico City)

Defaults in `RetentionProperties`: WhatsApp message ids 14 days; failed jobs 30 days; chat history 90 days; login records 365 days;
customers with no message and no appointment for 730 days are anonymized (name and number erased; appointments stay without the name).
The blacklist and the appointment history are never purged. Change the periods with `APP_RETENTION_*` and **write the decision in the privacy notice**.

## 8. Scaling beyond one instance (limits, on purpose)

- The per-customer lock (one message at a time per customer) is **in memory**: two instances can process two messages of the same customer at once.
  Before running two, replace it with a PostgreSQL advisory lock on the customer id.
- The per-IP login limit and the per-number message limit are in memory per instance: with N instances the real limits are N times higher.
- Everything else (queue with `FOR UPDATE SKIP LOCKED`, the exclusion constraint against double bookings, the retention job) is safe with several instances.

## 9. Load check

`WhatsAppWebhookTest.aBurstOfManyCustomers...` sends 120 customers at once through the real webhook and checks every one gets a `200` in seconds
and is processed once (the conversation is mocked there). A real load test against staging with Meta's payload shape (for example k6 with a
valid `X-Hub-Signature-256`) has **not** been run: do it before launch, aiming at the expected busiest minute times ten.
