package github.angellarios.chatbotai.service;

import github.angellarios.chatbotai.model.AuthAuditLogEntity;
import github.angellarios.chatbotai.model.AuthEvent;
import github.angellarios.chatbotai.repository.AuthAuditLogRepository;
import github.angellarios.chatbotai.util.RequestContext;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** RN-52: writes the audit trail. It joins the caller's transaction when there is one. */
@Service
public class AuthAuditService {

    private final AuthAuditLogRepository repository;

    public AuthAuditService(AuthAuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void record(AuthEvent event, Long userId, Long actorUserId, String emailAttempted,
                       RequestContext context, Map<String, Object> details) {
        AuthAuditLogEntity row = new AuthAuditLogEntity();
        row.setEvent(event);
        row.setUserId(userId);
        row.setActorUserId(actorUserId);
        row.setEmailAttempted(emailAttempted);
        row.setIp(context.ip());
        row.setUserAgent(context.userAgent());
        row.setDetails(details);
        repository.save(row);
    }

    public void record(AuthEvent event, Long userId, RequestContext context) {
        record(event, userId, null, null, context, null);
    }
}
