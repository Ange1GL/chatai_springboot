package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MvcResult;

/** RN-48..50, RN-55: login, lockout, refresh rotation, logout, password change. */
class AuthApiTest extends ApiTestSupport {

    @Autowired
    JwtEncoder jwtEncoder;

    private int auditCount(String event) {
        return jdbc.queryForObject("select count(*) from auth_audit_log where event = ?", Integer.class, event);
    }

    @Test
    void correctCredentialsReturnTokensAndTheUserWithoutAnySecret() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");

        mvc.perform(post("/auth/login").contentType("application/json").content("{\"email\":\"Owner@Example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.user.email").value("owner@example.com"))
                .andExpect(jsonPath("$.user.role").value("ADMIN"))
                .andExpect(content().string(not(containsString("passwordHash"))))
                .andExpect(content().string(not(containsString("argon2"))));
        assertThat(auditCount("LOGIN_SUCCESS")).isEqualTo(1);
    }

    @Test
    void theAccessTokenOpensMe() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession session = login("owner@example.com");
        mvc.perform(get("/auth/me").header("Authorization", bearer(session.accessToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("owner@example.com"));
    }

    @Test
    void wrongPasswordAndUnknownEmailGetTheSameAnswer() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        MvcResult wrong = loginRaw("owner@example.com", "Wrong-Password-123");
        MvcResult unknown = loginRaw("nobody@example.com", "Wrong-Password-123");
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(401);
        assertThat(wrong.getResponse().getContentAsString()).isEqualTo(unknown.getResponse().getContentAsString());
        assertThat(read(wrong, "$.code")).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void aDisabledUserCannotLogInAndTheAnswerIsTheSame() throws Exception {
        UserEntity user = createUser(UserRole.ADMIN, "off@example.com");
        user.setActive(false);
        users.saveAndFlush(user);
        MvcResult result = loginRaw("off@example.com", PASSWORD);
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(read(result, "$.code")).isEqualTo("INVALID_CREDENTIALS");
    }

    @Test
    void fiveFailuresLockTheAccountEvenForTheRightPassword() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        for (int i = 0; i < 5; i++) {
            assertThat(loginRaw("owner@example.com", "Wrong-Password-123").getResponse().getStatus()).isEqualTo(401);
        }
        assertThat(loginRaw("owner@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(401);
        assertThat(auditCount("LOGIN_LOCKED")).isGreaterThanOrEqualTo(2); // the 5th failure and the blocked right password
        assertThat(auditCount("LOGIN_FAILED")).isEqualTo(4);
        Instant lockedUntil = jdbc.queryForObject("select locked_until from app_user where email = 'owner@example.com'", Instant.class);
        assertThat(lockedUntil).isAfter(Instant.now().plus(10, ChronoUnit.MINUTES));
    }

    @Test
    void whenTheLockEndsTheUserCanLogInAndTheCounterStartsOver() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        for (int i = 0; i < 5; i++) {
            loginRaw("owner@example.com", "Wrong-Password-123");
        }
        jdbc.update("update app_user set locked_until = now() - interval '1 minute'");

        assertThat(loginRaw("owner@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select failed_login_attempts from app_user", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select locked_until from app_user", Instant.class)).isNull();
    }

    @Test
    void afterAnExpiredLockOneMoreFailureDoesNotLockAgainImmediately() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        for (int i = 0; i < 5; i++) {
            loginRaw("owner@example.com", "Wrong-Password-123");
        }
        jdbc.update("update app_user set locked_until = now() - interval '1 minute'");
        loginRaw("owner@example.com", "Wrong-Password-123");
        assertThat(jdbc.queryForObject("select failed_login_attempts from app_user", Integer.class)).isEqualTo(1);
        assertThat(loginRaw("owner@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void refreshRotatesAndASpentTokenRevokesTheWholeLogin() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession session = login("owner@example.com");

        MvcResult rotated = mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + session.refreshToken() + "\"}"))
                .andExpect(status().isOk()).andReturn();
        String newRefresh = read(rotated, "$.refreshToken");
        assertThat(newRefresh).isNotEqualTo(session.refreshToken());

        // the spent token again: theft is assumed, the family is revoked
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + session.refreshToken() + "\"}")).andExpect(status().isUnauthorized());
        assertThat(auditCount("TOKEN_REUSE_DETECTED")).isEqualTo(1);
        // so even the legitimate successor no longer works
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + newRefresh + "\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownRefreshTokenIsRefusedAndOnlyTheHashIsStored() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession session = login("owner@example.com");
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"definitely-not-a-token\"}")).andExpect(status().isUnauthorized());
        List<String> stored = jdbc.queryForList("select token_hash from refresh_token", String.class);
        assertThat(stored).hasSize(1).doesNotContain(session.refreshToken());
        assertThat(stored.getFirst()).hasSize(64); // SHA-256 in hex
    }

    @Test
    void logoutRevokesTheLogin() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession session = login("owner@example.com");
        mvc.perform(json(post("/auth/logout").header("Authorization", bearer(session.accessToken())),
                "{\"refreshToken\":\"" + session.refreshToken() + "\"}")).andExpect(status().isNoContent());
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + session.refreshToken() + "\"}")).andExpect(status().isUnauthorized());
        assertThat(auditCount("LOGOUT")).isEqualTo(1);
    }

    @Test
    void aTokenOfAnotherUserCannotBeUsedToLogOut() throws Exception {
        createUser(UserRole.ADMIN, "a@example.com");
        createUser(UserRole.ADMIN, "b@example.com");
        LoginSession a = login("a@example.com");
        LoginSession b = login("b@example.com");
        mvc.perform(json(post("/auth/logout").header("Authorization", bearer(b.accessToken())),
                "{\"refreshToken\":\"" + a.refreshToken() + "\"}")).andExpect(status().isNoContent());
        // a's login is still alive
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + a.refreshToken() + "\"}")).andExpect(status().isOk());
    }

    @Test
    void tenSimultaneousRefreshesOfTheSameTokenLeaveAtMostOneWinner() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession session = login("owner@example.com");
        CountDownLatch start = new CountDownLatch(1);
        int ok = 0;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + session.refreshToken() + "\"}"))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                if (result.get() == 200) {
                    ok++;
                }
            }
        }
        assertThat(ok).isLessThanOrEqualTo(1);
    }

    @Test
    void garbageOrForgedOrExpiredAccessTokensAreRefused() throws Exception {
        UserEntity user = createUser(UserRole.ADMIN, "owner@example.com");
        mvc.perform(get("/auth/me").header("Authorization", "Bearer not.a.jwt")).andExpect(status().isUnauthorized());
        mvc.perform(get("/auth/me")).andExpect(status().isUnauthorized());

        Instant past = Instant.now().minus(1, ChronoUnit.HOURS);
        JwtClaimsSet expired = JwtClaimsSet.builder().issuer("chatbotai").subject(String.valueOf(user.getId()))
                .issuedAt(past).expiresAt(past.plus(15, ChronoUnit.MINUTES)).build();
        String expiredToken = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expired)).getTokenValue();
        mvc.perform(get("/auth/me").header("Authorization", bearer(expiredToken))).andExpect(status().isUnauthorized());

        JwtClaimsSet wrongIssuer = JwtClaimsSet.builder().issuer("somebody-else").subject(String.valueOf(user.getId()))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plus(5, ChronoUnit.MINUTES)).build();
        String wrongIssuerToken = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), wrongIssuer)).getTokenValue();
        mvc.perform(get("/auth/me").header("Authorization", bearer(wrongIssuerToken))).andExpect(status().isUnauthorized());
    }

    @Test
    void aTokenOfADisabledUserStopsWorkingAtOnce() throws Exception {
        UserEntity user = createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession session = login("owner@example.com");
        user.setActive(false);
        users.saveAndFlush(user);
        mvc.perform(get("/auth/me").header("Authorization", bearer(session.accessToken()))).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ RN-55 and password change

    @Test
    void withATemporaryPasswordOnlyChangePasswordLogoutAndMeAreAllowed() throws Exception {
        createUser(UserRole.SUPERADMIN, "boss@example.com", PASSWORD, true);
        LoginSession session = login("boss@example.com");

        mvc.perform(get("/admin/users").header("Authorization", bearer(session.accessToken())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        mvc.perform(get("/auth/me").header("Authorization", bearer(session.accessToken())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mustChangePassword").value(true));

        MvcResult changed = mvc.perform(json(post("/auth/change-password").header("Authorization", bearer(session.accessToken())),
                "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"A-Brand-New-Password-42\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.mustChangePassword").value(false)).andReturn();

        mvc.perform(get("/admin/users").header("Authorization", bearer(read(changed, "$.accessToken")))).andExpect(status().isOk());
        assertThat(auditCount("PASSWORD_CHANGED")).isEqualTo(1);
    }

    @Test
    void changingThePasswordEndsEveryOtherSessionAndTheOldPasswordStopsWorking() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession first = login("owner@example.com");
        LoginSession second = login("owner@example.com");

        mvc.perform(json(post("/auth/change-password").header("Authorization", bearer(second.accessToken())),
                "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"A-Brand-New-Password-42\"}")).andExpect(status().isOk());

        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + first.refreshToken() + "\"}")).andExpect(status().isUnauthorized());
        assertThat(loginRaw("owner@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(401);
        assertThat(loginRaw("owner@example.com", "A-Brand-New-Password-42").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void changePasswordNeedsTheCurrentPasswordAndAStrongEnoughNewOne() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        LoginSession session = login("owner@example.com");
        String auth = bearer(session.accessToken());
        mvc.perform(json(post("/auth/change-password").header("Authorization", auth),
                "{\"currentPassword\":\"Not-The-Password-1\",\"newPassword\":\"A-Brand-New-Password-42\"}")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/auth/change-password").header("Authorization", auth),
                "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"short\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void validationRejectsMissingAndUnknownFields() throws Exception {
        mvc.perform(json(post("/auth/login"), "{\"email\":\"a@b.co\"}")).andExpect(status().isBadRequest());
        mvc.perform(json(post("/auth/login"), "{\"email\":\"a@b.co\",\"password\":\"x\",\"admin\":true}")).andExpect(status().isBadRequest());
        mvc.perform(json(post("/auth/login"), "{\"email\":")).andExpect(status().isBadRequest());
    }

    @Test
    void noPasswordOrHashEverReachesTheAuditLog() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        loginRaw("owner@example.com", "Wrong-Password-123");
        login("owner@example.com");
        String dump = String.join("|", jdbc.queryForList(
                "select coalesce(email_attempted,'') || coalesce(details::text,'') || coalesce(user_agent,'') from auth_audit_log", String.class));
        assertThat(dump).doesNotContain("Wrong-Password-123").doesNotContain(PASSWORD).doesNotContain("argon2");
    }
}
