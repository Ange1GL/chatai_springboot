package github.angellarios.chatbotai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The app starts against a real PostgreSQL: Flyway applies every migration to an empty database and
 * Hibernate ({@code ddl-auto=validate}) accepts the entities against that schema.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfig.class)
class ChatbotaiApplicationTests {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MockMvc mockMvc;

    @Test
    void everyMigrationAppliesToAnEmptyDatabase() {
        List<String> versions = jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class);
        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12");
    }

    @Test
    void theWholeSchemaExists() {
        List<String> tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public' and table_type = 'BASE TABLE'",
                String.class);
        assertThat(tables).contains(
                "shop_settings", "service", "business_hours", "time_block",
                "app_user", "refresh_token", "auth_audit_log",
                "customer", "conversation", "conversation_message", "processed_message", "ai_usage",
                "appointment", "blocked_customer", "blacklist_audit_log", "job");
    }

    @Test
    void shopSettingsIsASingleton() {
        // the database is shared by every test class and another one may have left the row: start from empty, whatever the order
        jdbc.update("delete from shop_settings");
        jdbc.update("insert into shop_settings (name) values ('Barbería')");
        org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("insert into shop_settings (shop_settings_id, name) values (2, 'Otra')"));
        jdbc.update("delete from shop_settings");
    }

    @Test
    void healthIsUpAndNothingElseIsExposed() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        // not exposed, and not open to the world either (deny by default)
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/beans")).andExpect(status().isUnauthorized());
    }
}

