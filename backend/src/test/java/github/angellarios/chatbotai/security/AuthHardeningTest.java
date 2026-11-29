package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.AuthEvent;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * RN-48, RN-52: what the acceptance tests ask beyond the happy paths: secrets never reach the logs (with the
 * chattiest log levels switched on), every audited event is really written with its IP and user agent, and
 * the standard security headers are sent.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
        "logging.level.github.angellarios.chatbotai=DEBUG",
        "logging.level.org.springframework.web=DEBUG",
        "logging.level.org.springframework.security=DEBUG",
        "logging.level.org.hibernate.SQL=DEBUG"
})
class AuthHardeningTest extends ApiTestSupport {

    private static final String LEAKY_PASSWORD = "Leaky-Password-Value-77";
    private static final String LEAKY_NEW_PASSWORD = "Leaky-New-Password-88";

    @Test
    void passwordsAndTokensNeverAppearInTheLogs(CapturedOutput output) throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com", LEAKY_PASSWORD, false);

        loginRaw("owner@example.com", "Wrong-Leaky-Password-1");                                  // failed login
        mvc.perform(json(post("/auth/login"), "{\"email\":\"owner@example.com\",\"password\":\"" + LEAKY_PASSWORD)) // broken JSON
                .andExpect(status().isBadRequest());
        LoginSession session = login("owner@example.com", LEAKY_PASSWORD);                        // successful login
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"leaky-unknown-refresh-token\"}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/auth/me").header("Authorization", bearer(session.accessToken()))).andExpect(status().isOk());
        MvcResult changed = mvc.perform(json(post("/auth/change-password").header("Authorization", bearer(session.accessToken())),
                "{\"currentPassword\":\"" + LEAKY_PASSWORD + "\",\"newPassword\":\"" + LEAKY_NEW_PASSWORD + "\"}")).andReturn();
        String newRefresh = read(changed, "$.refreshToken");
        mvc.perform(get("/auth/me").header("Authorization", "Bearer forged-leaky-access-token")).andExpect(status().isUnauthorized());

        String logs = output.getAll();
        assertThat(logs).isNotBlank();
        assertThat(logs)
                .doesNotContain(LEAKY_PASSWORD).doesNotContain(LEAKY_NEW_PASSWORD).doesNotContain("Wrong-Leaky-Password-1")
                .doesNotContain(session.accessToken()).doesNotContain(session.refreshToken()).doesNotContain(newRefresh)
                .doesNotContain("leaky-unknown-refresh-token").doesNotContain("forged-leaky-access-token")
                .doesNotContain("$argon2");
    }

    @Test
    void everyKindOfEventIsAudited() throws Exception {
        UserEntity boss = createUser(UserRole.SUPERADMIN, "boss@example.com");
        createUser(UserRole.SUPERADMIN, "second@example.com");
        UserEntity ana = createUser(UserRole.ADMIN, "ana@example.com");

        for (int i = 0; i < 5; i++) {
            loginRaw("ana@example.com", "Wrong-Password-123");                     // LOGIN_FAILED x4, LOGIN_LOCKED
        }
        jdbc.update("update app_user set locked_until = null, failed_login_attempts = 0 where email = 'ana@example.com'");
        LoginSession bossSession = login("boss@example.com");                      // LOGIN_SUCCESS
        String auth = bearer(bossSession.accessToken());
        MvcResult rotated = mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + bossSession.refreshToken() + "\"}"))
                .andExpect(status().isOk()).andReturn();                           // TOKEN_REFRESHED
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + bossSession.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());                             // TOKEN_REUSE_DETECTED
        LoginSession again = login("boss@example.com");
        auth = bearer(again.accessToken());

        mvc.perform(json(post("/admin/users").header("Authorization", auth),
                "{\"email\":\"new@example.com\",\"fullName\":\"New\",\"role\":\"ADMIN\",\"temporaryPassword\":\"Temporary-Pass-123\"}"))
                .andExpect(status().isCreated());                                  // USER_CREATED
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", auth), "{\"fullName\":\"Ana Maria\"}"))
                .andExpect(status().isOk());                                       // USER_UPDATED
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", auth), "{\"role\":\"SUPERADMIN\"}"))
                .andExpect(status().isOk());                                       // ROLE_CHANGED
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", auth), "{\"active\":false}"))
                .andExpect(status().isOk());                                       // USER_DISABLED
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", auth), "{\"active\":true}"))
                .andExpect(status().isOk());                                       // USER_ENABLED
        mvc.perform(json(post("/admin/users/" + ana.getId() + "/reset-password").header("Authorization", auth),
                "{\"temporaryPassword\":\"Another-Temporary-1\"}")).andExpect(status().isNoContent()); // PASSWORD_CHANGED
        mvc.perform(json(post("/auth/logout").header("Authorization", auth),
                "{\"refreshToken\":\"" + again.refreshToken() + "\"}")).andExpect(status().isNoContent()); // LOGOUT

        Set<String> recorded = new HashSet<>(jdbc.queryForList("select distinct event from auth_audit_log", String.class));
        Set<String> expected = new HashSet<>();
        Arrays.stream(AuthEvent.values()).forEach(e -> expected.add(e.name()));
        assertThat(recorded).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(boss.getId()).isNotNull();
        assertThat(rotated.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void auditRowsKeepTheCallersAddressAndUserAgentAndWhoDidIt() throws Exception {
        UserEntity boss = createUser(UserRole.SUPERADMIN, "boss@example.com");
        UserEntity ana = createUser(UserRole.ADMIN, "ana@example.com");
        mvc.perform(json(post("/auth/login").header("User-Agent", "AgendaApp/1.0").with(r -> {
            r.setRemoteAddr("203.0.113.9");
            return r;
        }), "{\"email\":\"boss@example.com\",\"password\":\"" + PASSWORD + "\"}")).andExpect(status().isOk());

        var row = jdbc.queryForMap("select host(ip) as ip, user_agent, user_id, email_attempted from auth_audit_log where event = 'LOGIN_SUCCESS'");
        assertThat(row.get("ip")).isEqualTo("203.0.113.9");
        assertThat(row.get("user_agent")).isEqualTo("AgendaApp/1.0");
        assertThat(row.get("user_id")).isEqualTo(boss.getId());

        String auth = bearer(login("boss@example.com").accessToken());
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", auth), "{\"active\":false}")).andExpect(status().isOk());
        var disabled = jdbc.queryForMap("select user_id, actor_user_id from auth_audit_log where event = 'USER_DISABLED'");
        assertThat(disabled.get("user_id")).isEqualTo(ana.getId());
        assertThat(disabled.get("actor_user_id")).isEqualTo(boss.getId());
    }

    @Test
    void sendsTheStandardSecurityHeadersAndNamesNoFramework() throws Exception {
        MvcResult result = mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andReturn();
        var response = result.getResponse();
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getHeader("X-Frame-Options")).isNotNull();
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        assertThat(response.getHeader("X-Powered-By")).isNull();
        assertThat(response.getHeader("Server")).isNull();
        List<String> names = List.copyOf(response.getHeaderNames());
        assertThat(names).doesNotContain("X-Application-Context");
    }
}
