package github.angellarios.chatbotai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.dto.request.UpdateUserRequest;
import github.angellarios.chatbotai.exception.ConflictException;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.service.UserService;
import github.angellarios.chatbotai.util.RequestContext;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/** RN-47, RN-51, RN-53: only a SUPERADMIN manages users. */
class UserApiTest extends ApiTestSupport {

    @Autowired
    UserService userService;

    private String superadminToken() throws Exception {
        createUser(UserRole.SUPERADMIN, "boss@example.com");
        return bearer(login("boss@example.com").accessToken());
    }

    private static String newUser(String email, String role) {
        return "{\"email\":\"" + email + "\",\"fullName\":\"Ana Perez\",\"role\":\"" + role
                + "\",\"temporaryPassword\":\"Temporary-Pass-123\"}";
    }

    @Test
    void whoCanCallWhat() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        String admin = bearer(login("owner@example.com").accessToken());
        String superadmin = superadminToken();

        mvc.perform(get("/admin/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/users").header("Authorization", admin)).andExpect(status().isForbidden());
        mvc.perform(json(post("/admin/users").header("Authorization", admin), newUser("x@example.com", "ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/users").header("Authorization", superadmin)).andExpect(status().isOk());
    }

    @Test
    void createsAUserWithATemporaryPassword() throws Exception {
        String superadmin = superadminToken();
        mvc.perform(json(post("/admin/users").header("Authorization", superadmin), newUser("Ana@Example.com", "ADMIN")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("ana@example.com"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.mustChangePassword").value(true))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        UserEntity created = users.findByEmail("ana@example.com").orElseThrow();
        assertThat(created.getPasswordHash()).startsWith("$argon2id$").doesNotContain("Temporary-Pass-123");
        assertThat(created.getCreatedBy()).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from auth_audit_log where event = 'USER_CREATED' and actor_user_id is not null", Integer.class)).isEqualTo(1);
    }

    @Test
    void refusesDuplicatesWeakPasswordsUnknownRolesAndUnknownFields() throws Exception {
        String superadmin = superadminToken();
        mvc.perform(json(post("/admin/users").header("Authorization", superadmin), newUser("ana@example.com", "ADMIN"))).andExpect(status().isCreated());
        mvc.perform(json(post("/admin/users").header("Authorization", superadmin), newUser("ANA@example.com", "ADMIN")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
        mvc.perform(json(post("/admin/users").header("Authorization", superadmin),
                "{\"email\":\"b@example.com\",\"fullName\":\"B\",\"role\":\"ADMIN\",\"temporaryPassword\":\"short\"}")).andExpect(status().isBadRequest());
        mvc.perform(json(post("/admin/users").header("Authorization", superadmin), newUser("c@example.com", "OWNER"))).andExpect(status().isBadRequest());
        mvc.perform(json(post("/admin/users").header("Authorization", superadmin), newUser("not-an-email", "ADMIN"))).andExpect(status().isBadRequest());
        mvc.perform(json(post("/admin/users").header("Authorization", superadmin),
                "{\"email\":\"d@example.com\",\"fullName\":\"D\",\"role\":\"ADMIN\",\"temporaryPassword\":\"Temporary-Pass-123\",\"active\":false}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listsWithKeysetPagesThatNeitherRepeatNorSkip() throws Exception {
        String superadmin = superadminToken();
        for (int i = 1; i <= 6; i++) {
            createUser(UserRole.ADMIN, "user" + i + "@example.com");
        }
        List<String> seen = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10; page++) {
            MvcResult result = mvc.perform(get("/admin/users").header("Authorization", superadmin)
                    .param("limit", "3").param(cursor == null ? "ignored" : "cursor", cursor == null ? "x" : cursor))
                    .andExpect(status().isOk()).andReturn();
            List<String> emails = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.items[*].email");
            seen.addAll(emails);
            Object next = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.nextCursor");
            if (next == null) {
                break;
            }
            cursor = (String) next;
        }
        assertThat(seen).hasSize(7).doesNotHaveDuplicates().isSorted();
        mvc.perform(get("/admin/users").header("Authorization", superadmin).param("limit", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/admin/users").header("Authorization", superadmin).param("limit", "101")).andExpect(status().isBadRequest());
    }

    @Test
    void editsNameAndProfile() throws Exception {
        String superadmin = superadminToken();
        UserEntity ana = createUser(UserRole.ADMIN, "ana@example.com");
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", superadmin), "{\"fullName\":\"Ana Maria\",\"role\":\"SUPERADMIN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Ana Maria")).andExpect(jsonPath("$.role").value("SUPERADMIN"));
        assertThat(jdbc.queryForObject("select count(*) from auth_audit_log where event in ('ROLE_CHANGED','USER_UPDATED')", Integer.class)).isEqualTo(2);
    }

    @Test
    void anEmptyPatchOrAnUnknownUserIsRefused() throws Exception {
        String superadmin = superadminToken();
        UserEntity ana = createUser(UserRole.ADMIN, "ana@example.com");
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", superadmin), "{}")).andExpect(status().isBadRequest());
        mvc.perform(json(patch("/admin/users/999999").header("Authorization", superadmin), "{\"fullName\":\"X\"}")).andExpect(status().isNotFound());
    }

    @Test
    void disablingAUserEndsTheirSessionsAndLoginAtOnce() throws Exception {
        String superadmin = superadminToken();
        UserEntity ana = createUser(UserRole.ADMIN, "ana@example.com");
        LoginSession session = login("ana@example.com");

        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", superadmin), "{\"active\":false}")).andExpect(status().isOk());

        mvc.perform(get("/auth/me").header("Authorization", bearer(session.accessToken()))).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + session.refreshToken() + "\"}")).andExpect(status().isUnauthorized());
        assertThat(loginRaw("ana@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(401);
        assertThat(jdbc.queryForObject("select count(*) from auth_audit_log where event = 'USER_DISABLED'", Integer.class)).isEqualTo(1);

        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", superadmin), "{\"active\":true}")).andExpect(status().isOk());
        assertThat(loginRaw("ana@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void changingAProfileEndsTheirSessions() throws Exception {
        String superadmin = superadminToken();
        UserEntity ana = createUser(UserRole.ADMIN, "ana@example.com");
        LoginSession session = login("ana@example.com");
        mvc.perform(json(patch("/admin/users/" + ana.getId()).header("Authorization", superadmin), "{\"role\":\"SUPERADMIN\"}")).andExpect(status().isOk());
        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + session.refreshToken() + "\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void aSuperadminCannotDisableOrDemoteThemselves() throws Exception {
        String superadmin = superadminToken();
        createUser(UserRole.SUPERADMIN, "other@example.com");
        Long self = users.findByEmail("boss@example.com").orElseThrow().getId();
        mvc.perform(json(patch("/admin/users/" + self).header("Authorization", superadmin), "{\"active\":false}")).andExpect(status().isForbidden());
        mvc.perform(json(patch("/admin/users/" + self).header("Authorization", superadmin), "{\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());
    }

    @Test
    void theLastActiveSuperadminCannotBeDisabledOrDemotedByAnyone() {
        UserEntity onlySuperadmin = createUser(UserRole.SUPERADMIN, "boss@example.com");
        UserEntity someoneElse = createUser(UserRole.ADMIN, "admin@example.com");

        assertThatThrownBy(() -> userService.update(someoneElse.getId(), onlySuperadmin.getId(),
                new UpdateUserRequest(null, null, false), RequestContext.none()))
                .isInstanceOf(ConflictException.class).hasMessageContaining("last active superadmin");
        assertThatThrownBy(() -> userService.update(someoneElse.getId(), onlySuperadmin.getId(),
                new UpdateUserRequest(null, UserRole.ADMIN, null), RequestContext.none()))
                .isInstanceOf(ConflictException.class);
        assertThat(users.findById(onlySuperadmin.getId()).orElseThrow().isActive()).isTrue();

        // with a second superadmin the first can be demoted
        createUser(UserRole.SUPERADMIN, "second@example.com");
        userService.update(someoneElse.getId(), onlySuperadmin.getId(), new UpdateUserRequest(null, UserRole.ADMIN, null), RequestContext.none());
        assertThat(users.findById(onlySuperadmin.getId()).orElseThrow().getRole()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    void resettingAPasswordForcesAChangeAndUnlocksAndEndsSessions() throws Exception {
        String superadmin = superadminToken();
        UserEntity ana = createUser(UserRole.ADMIN, "ana@example.com");
        LoginSession session = login("ana@example.com");
        for (int i = 0; i < 5; i++) {
            loginRaw("ana@example.com", "Wrong-Password-123");
        }

        mvc.perform(json(post("/admin/users/" + ana.getId() + "/reset-password").header("Authorization", superadmin),
                "{\"temporaryPassword\":\"Another-Temporary-1\"}")).andExpect(status().isNoContent());

        mvc.perform(json(post("/auth/refresh"), "{\"refreshToken\":\"" + session.refreshToken() + "\"}")).andExpect(status().isUnauthorized());
        MvcResult relogin = loginRaw("ana@example.com", "Another-Temporary-1");
        assertThat(relogin.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(relogin, "$.user.mustChangePassword")).isEqualTo("true");
        mvc.perform(json(post("/admin/users/999999/reset-password").header("Authorization", superadmin),
                "{\"temporaryPassword\":\"Another-Temporary-1\"}")).andExpect(status().isNotFound());
        mvc.perform(json(post("/admin/users/" + ana.getId() + "/reset-password").header("Authorization", superadmin),
                "{\"temporaryPassword\":\"short\"}")).andExpect(status().isBadRequest());
    }
}
