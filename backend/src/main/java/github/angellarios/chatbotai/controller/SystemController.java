package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.response.AiUsageResponse;
import github.angellarios.chatbotai.dto.response.AuditEntryResponse;
import github.angellarios.chatbotai.dto.response.PageResponse;
import github.angellarios.chatbotai.dto.response.SystemHealthResponse;
import github.angellarios.chatbotai.model.AuthEvent;
import github.angellarios.chatbotai.model.BlacklistAction;
import github.angellarios.chatbotai.service.SystemAdminService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** RN-51: SUPERADMIN only (the ADMIN gets 403, see SecurityConfig): audit logs, AI usage and system health. */
@RestController
@RequestMapping("/admin/system")
public class SystemController {

    private static final String CURSOR = "^\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z\\|\\d{1,18}$";

    private final SystemAdminService system;

    public SystemController(SystemAdminService system) {
        this.system = system;
    }

    @GetMapping("/audit/auth")
    public PageResponse<AuditEntryResponse> authAudit(
            @RequestParam(required = false) AuthEvent event,
            @RequestParam(required = false) Long userId,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam(required = false) @Pattern(regexp = CURSOR, message = "Invalid cursor") String cursor) {
        return system.authAudit(event, userId, limit, cursor);
    }

    @GetMapping("/audit/blacklist")
    public PageResponse<AuditEntryResponse> blacklistAudit(
            @RequestParam(required = false) BlacklistAction action,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam(required = false) @Pattern(regexp = CURSOR, message = "Invalid cursor") String cursor) {
        return system.blacklistAudit(action, limit, cursor);
    }

    @GetMapping("/ai-usage")
    public AiUsageResponse aiUsage(@RequestParam(defaultValue = "14") @Min(1) @Max(90) int days) {
        return system.aiUsage(days);
    }

    @GetMapping("/health")
    public SystemHealthResponse health() {
        return system.health();
    }
}
