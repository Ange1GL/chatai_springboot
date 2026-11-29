package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.client.ai.AssistantClient;
import github.angellarios.chatbotai.config.AiProperties;
import github.angellarios.chatbotai.config.WhatsAppCloudProperties;
import github.angellarios.chatbotai.dto.response.AiUsageResponse;
import github.angellarios.chatbotai.dto.response.AuditEntryResponse;
import github.angellarios.chatbotai.dto.response.PageResponse;
import github.angellarios.chatbotai.dto.response.SystemHealthResponse;
import github.angellarios.chatbotai.exception.BadRequestException;
import github.angellarios.chatbotai.model.AuthAuditLogEntity;
import github.angellarios.chatbotai.model.AuthEvent;
import github.angellarios.chatbotai.model.BlacklistAction;
import github.angellarios.chatbotai.model.BlacklistAuditLogEntity;
import github.angellarios.chatbotai.repository.AiUsageRepository;
import github.angellarios.chatbotai.repository.AuthAuditLogRepository;
import github.angellarios.chatbotai.repository.BlacklistAuditLogRepository;
import github.angellarios.chatbotai.repository.JobCountRow;
import github.angellarios.chatbotai.repository.JobRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-51: what only the superadmin sees: the audit logs, the cost of the AI, and whether the system is alive. */
@Service
public class SystemAdminService {

    private static final Logger log = LoggerFactory.getLogger(SystemAdminService.class);
    /** The first page starts after "the end of time". */
    private static final Instant END_OF_TIME = Instant.parse("9999-12-31T00:00:00Z");

    private final AuthAuditLogRepository authAudit;
    private final BlacklistAuditLogRepository blacklistAudit;
    private final AiUsageRepository aiUsage;
    private final JobRepository jobs;
    private final WhatsAppCloudProperties whatsApp;
    private final AssistantClient assistant;
    private final AiProperties aiProperties;
    private final ShopService shop;
    private final Clock clock;

    public SystemAdminService(AuthAuditLogRepository authAudit, BlacklistAuditLogRepository blacklistAudit, AiUsageRepository aiUsage, JobRepository jobs,
                              WhatsAppCloudProperties whatsApp, AssistantClient assistant, AiProperties aiProperties, ShopService shop, Clock clock) {
        this.authAudit = authAudit;
        this.blacklistAudit = blacklistAudit;
        this.aiUsage = aiUsage;
        this.jobs = jobs;
        this.whatsApp = whatsApp;
        this.assistant = assistant;
        this.aiProperties = aiProperties;
        this.shop = shop;
        this.clock = clock;
    }

    /** The login and user-management log (RN-52), newest first. The cursor is {@code <instant>|<id>}. */
    @Transactional(readOnly = true)
    public PageResponse<AuditEntryResponse> authAudit(AuthEvent event, Long userId, int limit, String cursor) {
        Cursor after = Cursor.parse(cursor);
        List<AuthAuditLogEntity> rows = authAudit.page(event == null ? "" : event.name(), userId == null ? -1 : userId, after.at(), after.id(), limit + 1);
        return page(rows, limit, AuthAuditLogEntity::getCreatedAt, AuthAuditLogEntity::getId,
                a -> new AuditEntryResponse(a.getId(), a.getEvent().name(), a.getUserId(), a.getActorUserId(), a.getEmailAttempted(),
                        a.getIp() == null ? null : a.getIp().getHostAddress(), a.getDetails(), a.getCreatedAt()));
    }

    /** Every add and remove of a blocked number (RN-45), newest first. */
    @Transactional(readOnly = true)
    public PageResponse<AuditEntryResponse> blacklistAudit(BlacklistAction action, int limit, String cursor) {
        Cursor after = Cursor.parse(cursor);
        List<BlacklistAuditLogEntity> rows = blacklistAudit.page(action == null ? "" : action.name(), after.at(), after.id(), limit + 1);
        return page(rows, limit, BlacklistAuditLogEntity::getCreatedAt, BlacklistAuditLogEntity::getId,
                a -> new AuditEntryResponse(a.getId(), a.getAction().name(), null, a.getActorUserId(), String.valueOf(a.getBlockedCustomerId()), null, a.getDetails(), a.getCreatedAt()));
    }

    /** RN-33: tokens per day and model for the last {@code days} days (the shop's days), and the last 24 hours against the budget. */
    @Transactional(readOnly = true)
    public AiUsageResponse aiUsage(int days) {
        Instant now = clock.instant();
        String zoneId = shop.get().timeZone();
        ZoneId zone = ZoneId.of(zoneId);
        LocalDate firstDay = now.atZone(zone).toLocalDate().minusDays(days - 1L);
        var entries = aiUsage.perDayAndModel(firstDay.atStartOfDay(zone).toInstant(), zoneId).stream()
                .map(r -> new AiUsageResponse.Entry(r.getDay(), r.getModel(), r.getInputTokens(), r.getOutputTokens(), r.getCalls())).toList();
        return new AiUsageResponse(days, entries, aiUsage.tokensSince(now.minus(Duration.ofHours(24))), aiProperties.dailyTokenBudget());
    }

    /** The database answers, the queues, whether WhatsApp and the AI are set up. Never a secret. */
    @Transactional(readOnly = true)
    public SystemHealthResponse health() {
        boolean database;
        Map<String, Map<String, Long>> queues = new TreeMap<>();
        try {
            database = jobs.ping() == 1;
            for (JobCountRow row : jobs.countByQueueAndStatus()) {
                queues.computeIfAbsent(row.getQueue(), q -> new TreeMap<>()).put(row.getStatus().name(), row.getTotal());
            }
        } catch (RuntimeException e) {
            log.warn("The health check could not reach the database: {}", e.toString());
            database = false;
        }
        boolean aiOn = aiProperties.enabled() && assistant.available();
        return new SystemHealthResponse(database, queues, whatsApp.senderEnabled(), aiOn, aiOn ? aiProperties.model() : null);
    }

    // ------------------------------------------------------------------ keyset helpers

    private record Cursor(Instant at, long id) {
        static Cursor parse(String raw) {
            if (raw == null) {
                return new Cursor(END_OF_TIME, Long.MAX_VALUE);
            }
            try {
                int bar = raw.indexOf('|');
                return new Cursor(Instant.parse(raw.substring(0, bar)), Long.parseLong(raw.substring(bar + 1)));
            } catch (RuntimeException e) {
                throw new BadRequestException("INVALID_CURSOR", "Invalid cursor");
            }
        }
    }

    /** {@code rows} holds up to limit + 1 entries: the extra one only says there is a next page. */
    private static <T> PageResponse<AuditEntryResponse> page(List<T> rows, int limit, Function<T, Instant> at, Function<T, Long> id, Function<T, AuditEntryResponse> map) {
        List<T> page = rows.subList(0, Math.min(limit, rows.size()));
        String next = rows.size() > limit ? at.apply(page.getLast()) + "|" + id.apply(page.getLast()) : null;
        return new PageResponse<>(page.stream().map(map).toList(), next);
    }
}
