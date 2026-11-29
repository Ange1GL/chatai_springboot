package github.angellarios.chatbotai;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.UserRepository;
import github.angellarios.chatbotai.service.CatalogService;
import github.angellarios.chatbotai.service.PasswordService;
import github.angellarios.chatbotai.service.ShopSeeder;
import github.angellarios.chatbotai.service.ShopService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Shared setup for the API tests: a real database, a clean auth schema before each test, and small helpers. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
public abstract class ApiTestSupport {

    public static final String PASSWORD = "Correct-Horse-Battery-9";

    @Autowired
    protected MockMvc mvc;
    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected UserRepository users;
    @Autowired
    protected PasswordService passwords;
    @Autowired
    protected ShopSeeder shopSeeder;
    @Autowired
    protected ShopService shopService;
    @Autowired
    protected CatalogService catalogService;
    @Autowired
    EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void cleanAuthTables() {
        jdbc.execute("truncate table blacklist_audit_log, auth_audit_log, refresh_token, app_user restart identity cascade");
    }


    /** Empties the shop tables and loads the starting data (settings, 3 services, Mon-Sat hours). */
    protected void resetShop() {
        jdbc.execute("truncate table appointment, ai_usage, conversation_message, conversation, customer, service, business_hours, time_block, shop_settings restart identity cascade");
        shopSeeder.seed("Barbería");
        shopService.clearCache();
        catalogService.clearCache();
    }

    /** Counts the SQL statements Hibernate prepares while {@code work} runs. */
    protected long countStatements(ThrowingRunnable work) throws Exception {
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        work.run();
        return statistics.getPrepareStatementCount();
    }

    @FunctionalInterface
    protected interface ThrowingRunnable {
        void run() throws Exception;
    }
    protected UserEntity createUser(UserRole role, String email) {
        return createUser(role, email, PASSWORD, false);
    }

    protected UserEntity createUser(UserRole role, String email, String password, boolean mustChangePassword) {
        UserEntity user = new UserEntity();
        user.setEmail(email);
        user.setFullName("Test " + role);
        user.setRole(role);
        user.setPasswordHash(passwords.hash(password));
        user.setMustChangePassword(mustChangePassword);
        return users.saveAndFlush(user);
    }

    protected MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    protected MvcResult loginRaw(String email, String password) throws Exception {
        return mvc.perform(json(post("/auth/login"), "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")).andReturn();
    }

    protected LoginSession login(String email) throws Exception {
        return login(email, PASSWORD);
    }

    protected LoginSession login(String email, String password) throws Exception {
        MvcResult result = loginRaw(email, password);
        if (result.getResponse().getStatus() != 200) {
            throw new AssertionError("login failed with " + result.getResponse().getStatus() + ": " + result.getResponse().getContentAsString());
        }
        String body = result.getResponse().getContentAsString();
        return new LoginSession(JsonPath.read(body, "$.accessToken"), JsonPath.read(body, "$.refreshToken"));
    }

    protected String bearer(String accessToken) {
        return "Bearer " + accessToken;
    }

    protected static String read(MvcResult result, String path) throws Exception {
        Object value = JsonPath.read(result.getResponse().getContentAsString(), path);
        return String.valueOf(value);
    }

    public record LoginSession(String accessToken, String refreshToken) {
    }
}

