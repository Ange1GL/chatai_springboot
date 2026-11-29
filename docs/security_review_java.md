# Security review: backend_java (phase 12)

What was checked, how, and what is left. A code and test review by the developer (and an AI assistant), **not an external
penetration test**. Do one before real customer data if the shop's risk needs it.

## Checked and held

| Area | What was checked | Evidence |
|---|---|---|
| Webhook | Signature (HMAC-SHA256 over the raw bytes, constant time) checked before parsing; a bad or missing signature is 403 and never processed; the verify token is a different secret; duplicates processed once (also 10 at once); a burst of 120 customers answered fast | `WhatsAppWebhookTest` |
| Deny by default | Every mapped route is walked: anonymous gets 401 except login, refresh, health and the webhook; unlisted paths and `/actuator/env` are refused even for a superadmin; `/admin/system/**` is superadmin only | `SecurityRoutesTest`, `AdminApiTest` |
| Auth | Argon2id, 12+ characters, lockout after 5, rotating refresh tokens stored as SHA-256 hash with reuse detection, generic login error, user re-read from the database on every request (a disabled user stops at once), no secret in the logs at DEBUG | `AuthApiTest`, `AuthHardeningTest` |
| Rate limits | Per-IP on `/auth/*`; per-number on messages. Behind the balancer the real client IP is used only when the peer is a trusted proxy, and a made-up `X-Forwarded-For` does not help | `ForwardedHeadersTest` |
| Double booking | The database exclusion constraint decides; 20 parallel attempts, one wins; the swap of a reschedule is one transaction | `AppointmentConstraintTest`, `ConversationManageTest` |
| AI boundaries | The model never receives a phone or a customer id as a parameter (the tools are built per message and hold the customer); inputs re-validated; no confirm tool; output guard drops invented prices and times, "your booking is done" claims, durations, links, emails, long numbers, mentions of instructions or the blacklist; redacted input; timeout; a late tool call after the timeout holds nothing; daily token budget | `ConversationAiTest`, `AssistantGuardTest`, `RedactorTest` |
| Personal data | Logs carry no phone numbers or message text, even on failures; retention job; erase-on-request that keeps appointment history and the blacklist; the blacklist reason is never in the customer API | `LogPrivacyTest`, `RetentionAndPrivacyTest`, `AdminApiTest` |
| Secrets | No defaults for secrets in prod; the app fails to start without them; the WhatsApp secrets are environment variables (nothing of Meta's is stored in the database); the webhook secrets are required at startup; secret-bearing records and settings mask `toString()` | `AuthHardeningTest`, `WhatsAppWebhookTest`, `WhatsAppClientTest` |
| Container | Non-root user, JRE image, no secrets in the image or build args, `.dockerignore` excludes `.env` and tests, healthy with the prod profile against a real database | run by hand: image started with the prod profile, liveness UP, 0 errors in the log |
| Supply chain | Maven Central only, versions from the Boot and Spring AI BOMs, enforcer requires JDK 25, CI pins actions by commit SHA with read-only permissions and runs an OSV scan | `.github/workflows/backend-java.yml` (the workflow itself has **not** run: there is no repository yet) |

## Bugs found and fixed while hardening

- Retention steps called each other inside one class, so Spring's transaction never started and every delete failed (caught by the test, which
  is why the deleting side is a separate bean, `RetentionStore`).
- Proxy trust regexes written with backslashes were eaten by `.properties` parsing in a test and made a proxy look untrusted; the prod YAML uses `[.]` and `[0-9]` so it works in YAML, properties and environment variables.
- (Phase 8) "sí pero mejor a las 5" confirmed an appointment. **The NestJS `backend/` still has this bug.**

## Residual risks (decide, accept or fix)

1. **Two instances:** the per-customer lock, the login limit and the message limit are in memory per instance (see the runbook, section 8).
2. **JWT is HS256 with one shared secret.** Rotating it logs everyone out; there is no key id. Acceptable for one owner; revisit with RS256 if more services verify tokens.
3. **Admin actions on appointments are not audited** (who cancelled what). Add event types to the audit log if the owner wants it.
4. **No CORS configuration:** fine for a server-to-server API, add an explicit allow-list when the web panel exists. The panel must keep the access token in memory, not `localStorage`.
5. **Admin cancel sends no WhatsApp message** (Meta's 24-hour rule): the customer is not told unless the owner calls.
6. **Prompt injection** is reduced by design (the model cannot touch another customer, confirm, or state a price), not eliminated: a customer can still get the model to say odd things that pass the guard. The guard is a deny-list plus "only what a tool returned" for prices and times.
7. **Not tested against real services:** DeepSeek (tool calling with the chosen model, answer quality, latency), Meta's real payloads and templates, Supabase (extension rights, pooler and `statement_timeout`), a restore from backup.
8. `FAILED` jobs are purged after 30 days and **not retried**: a customer whose reply failed for good must write again.
9. No WAF or edge rate limit: put the load balancer's own limits in front of `/webhooks/whatsapp` and `/auth/*` if the endpoint is attacked.
