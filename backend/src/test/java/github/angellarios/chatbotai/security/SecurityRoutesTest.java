package github.angellarios.chatbotai.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import github.angellarios.chatbotai.ApiTestSupport;
import github.angellarios.chatbotai.model.UserRole;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** RN-51: deny by default. Walks every route the application maps, so a new endpoint cannot be left open by accident. */
class SecurityRoutesTest extends ApiTestSupport {

    record Route(HttpMethod method, String path) {
        String label() {
            return method + " " + path;
        }
    }

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    private List<Route> routes() {
        List<Route> routes = new ArrayList<>();
        for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                for (var method : info.getMethodsCondition().getMethods()) {
                    routes.add(new Route(HttpMethod.valueOf(method.name()), pattern.replaceAll("\\{[^}]+}", "1")));
                }
            }
        }
        return routes;
    }

    @Test
    void theOnlyOpenRoutesAreTheSessionOnesAndMetasWebhook() {
        List<Route> routes = routes();
        assertThat(routes.size()).isGreaterThanOrEqualTo(9);
        // everything the application maps except login and refresh must refuse an anonymous caller
        List<String> open = new ArrayList<>();
        for (Route route : routes) {
            try {
                int status = mvc.perform(request(route.method(), route.path())).andReturn().getResponse().getStatus();
                if (status != 401) {
                    open.add(route.label() + " -> " + status);
                }
            } catch (Exception e) {
                throw new AssertionError(route.label(), e);
            }
        }
        // the public ones answer in their own way: login 400 (no body), refresh 401 (no refresh token, so it is not "open"),
        // logout 204 (nothing to revoke, still deletes the cookies), csrf 204 (hands out the CSRF cookie), the webhook 403 (not signed by Meta)
        assertThat(open).containsExactlyInAnyOrder("POST /auth/login -> 400", "POST /auth/logout -> 204", "GET /auth/csrf -> 204",
                "GET /webhooks/whatsapp -> 403", "POST /webhooks/whatsapp -> 403",
                "GET /hello -> 200");   // the public page used as the privacy policy link for Meta (static/hello.html)
    }

    @Test
    void aForgedTokenIsRefusedEverywhere() throws Exception {
        for (Route route : routes()) {
            if (route.path().equals("/auth/login") || route.path().equals("/auth/refresh") || route.path().equals("/webhooks/whatsapp")) {
                continue;
            }
            mvc.perform(request(route.method(), route.path()).header("Authorization", "Bearer forged.token.value"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void unlistedPathsAreDeniedEvenForALoggedInSuperadmin() throws Exception {
        createUser(UserRole.SUPERADMIN, "boss@example.com");
        String token = bearer(login("boss@example.com").accessToken());
        mvc.perform(request(HttpMethod.GET, "/not-listed").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(request(HttpMethod.GET, "/actuator/env").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(request(HttpMethod.GET, "/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void anAdminReachesAdminRoutesButNeverUserManagement() throws Exception {
        createUser(UserRole.ADMIN, "owner@example.com");
        String token = bearer(login("owner@example.com").accessToken());
        mvc.perform(request(HttpMethod.GET, "/admin/users").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(request(HttpMethod.GET, "/admin/users/1").header("Authorization", token)).andExpect(status().isForbidden());
        // an /admin route that does not exist is a 404 for an authorized caller (not a 403): the role check passed
        mvc.perform(request(HttpMethod.GET, "/admin/not-a-route").header("Authorization", token)).andExpect(status().isNotFound());
    }

    @Test
    void aSuperadminInheritsTheAdminPermissions() throws Exception {
        createUser(UserRole.SUPERADMIN, "boss@example.com");
        String token = bearer(login("boss@example.com").accessToken());
        mvc.perform(request(HttpMethod.GET, "/admin/not-a-route").header("Authorization", token)).andExpect(status().isNotFound());
    }
}

