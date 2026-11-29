# WhatsApp + AI workflow (backend_java)

How a customer message travels from WhatsApp to the AI and back, what each step logs, and how it compares with the `bookingai_app`
reference. Written from the code as it is; **not yet run against the real Meta and DeepSeek services end to end.**

## 1. The flow, step by step

```
Customer (WhatsApp)
   │  message
   ▼
Meta Cloud API ──POST /webhooks/whatsapp (signed with the app secret)──► your server (ngrok in development)
   ▼
WhatsAppWebhookController.receive        reads the RAW bytes, logs "Webhook POST received"
   ▼
WebhookService.receive                   HMAC-SHA256 of the raw body vs X-Hub-Signature-256  (bad = 403, nothing runs)
   ▼                                     then parses; an unreadable but signed body is acknowledged (200) and ignored
WhatsAppIngress.handle                   per message: log metadata → duplicate? → blocked number? → rate limit? → queue
   ▼                                     (answers 200 to Meta fast: everything slow is queued)
Job queue "whatsapp-incoming" (PostgreSQL, retries)
   ▼
ConversationService.process              one message at a time per customer; state machine kept in the database
   │   buttons and lists, "mis citas", names, days, times  ──► fixed rules, NO AI call
   │   free text the rules cannot read (service, day or slot step)
   ▼
AssistantService.interpret ──► DeepSeek  tools: get_catalog, get_available_slots, hold_slot, not_understood
   │                                     the model never confirms, never sees a phone number, never invents a price or time
   ▼
AssistantGuard                           drops invented prices/times, "your booking is done" claims, links, durations, leaks
   ▼
Reply (text / buttons / list) ──► job queue "whatsapp-send" ──► WhatsAppClient ──► Meta ──► Customer
```

The AI is reached only from `ConversationService.misunderstood`, and never at the confirmation step: confirming an appointment is always a
button or an explicit yes decided by the backend (RN-09).

## 2. What the logs show (INFO, no message text, numbers masked)

A normal message with the rules answering:
```
Webhook POST received: 612 bytes, signature header sent=true
Webhook POST accepted and handed over
WhatsApp message received id=wamid.… type=TEXT from=***5678
WhatsApp message queued for the conversation id=wamid.…
Conversation turn started: step=IDLE input=TEXT id=wamid.…
Conversation turn done: step IDLE -> SELECTING_SERVICE, reply=LIST (queued to send) id=wamid.…
WhatsApp reply sent to ***5678
```
When the AI is asked (free text the rules could not read) you also see:
```
Asking the AI (the rules could not read this message): model=deepseek-flash
The AI answered: tokens in=… out=…
The AI answer passed the output guard and is used (… chars)      | The AI held a slot: … | The AI said it could not help … | The AI answer was dropped by the output guard
```
Where it stops tells you what is wrong:

| Last line you see | Meaning | Check |
|---|---|---|
| nothing | the request never reached the app | ngrok running? URL ends in `/webhooks/whatsapp`? app on the right port (8082)? |
| `Webhook GET rejected` | verify token differs | `WHATSAPP_VERIFY_TOKEN` equals the text in Meta's panel |
| `Webhook POST rejected` | signature differs | `WHATSAPP_APP_SECRET` is the real one (Meta, App settings, Basic) |
| `ignored: already processed` | Meta redelivered it | normal |
| `Message dropped: rate limit` | more than 20 messages a minute from that number | normal for a burst |
| `Conversation step failed` | an error in a step | the stack trace below it |
| `WhatsApp send failed: status 401/403` | `SYSTEM_USER_EMPLOYEE_META` expired or wrong | create a new system-user token |
| `WhatsApp send failed: status 400/131047` | outside the 24-hour window or a bad number id | `WHATSAPP_PHONE_NUMBER_ID` |
| `The AI gave no answer` | DeepSeek timed out or failed (key, credit, model) | `DEEPSEEK_API_KEY`, balance, `DEEPSEEK_MODEL` |

## 3. Setting it up (development)

1. `.env` has `WHATSAPP_VERIFY_TOKEN`, `WHATSAPP_APP_SECRET`, `SYSTEM_USER_EMPLOYEE_META`, `WHATSAPP_PHONE_NUMBER_ID` and `DEEPSEEK_API_KEY`.
2. Start the database (`docker compose -f ../docker/compose.yaml up -d`) and the app (`./mvnw spring-boot:run`, port 8082).
3. `ngrok http 8082` (the agent must be 3.30 or newer for a free account).
4. In Meta, webhook URL `https://<ngrok-address>/webhooks/whatsapp` and the same verify token, "Verificar y guardar", then subscribe to `messages`.
5. Write to the WhatsApp number from a phone that is allowed to talk to it (in Meta's test mode only the numbers you added). Watch the console.

## 4. Compared with the reference (`bookingai_app`)

| | Reference | This app |
|---|---|---|
| Receive | controller → verify HMAC → parse → `receive` | the same |
| Hand-off | `@Async` bounded executor (2-4 threads, queue 100); a lost message is not retried | durable PostgreSQL queue with retries; nothing is lost on a restart |
| Who answers | the AI agent for EVERY message (tools with the customer in the context) | fixed rules and WhatsApp lists/buttons first; the AI only for free text the rules cannot read |
| Reply | Cloud API; without a token a "demo" mode only logs | Cloud API through the send queue; without a token the job fails with a clear error and is retried |
| Duplicates, blocked numbers, rate limit | not in the controller | done before anything else |
| Confirming a booking | by the model's tools | never by the model: a button or explicit yes, decided by the backend |

The reference lets the AI lead the whole conversation; this app keeps the booking deterministic (cheaper, predictable, safe against prompt
injection) and uses the AI as a reader of free text. If you want the AI to lead the whole conversation (for example a greeting like "quiero
cortarme el pelo mañana en la tarde" at the very first message), that is a design change: say so and it can be done by calling the assistant
earlier in `ConversationService.onIdle`, keeping the same tools and the same guard.
