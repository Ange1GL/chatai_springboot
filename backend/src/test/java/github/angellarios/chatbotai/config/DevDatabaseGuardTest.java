package github.angellarios.chatbotai.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A dev run must never migrate somebody else's database because a DB_URL was left on the machine. */
class DevDatabaseGuardTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://localhost:5436/barbershop_java",
            "jdbc:postgresql://127.0.0.1:5436/barbershop_java",
            "jdbc:postgresql://[::1]:5436/barbershop_java",
            "jdbc:postgresql://host.docker.internal:5436/barbershop_java",
            "jdbc:postgresql://LOCALHOST/x?user=admin&password=admin"})
    void aLocalDatabaseIsAccepted(String url) {
        assertThatCode(() -> DevDatabaseGuard.check(url)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://db.example.com:5432/app",
            "jdbc:postgresql://10.0.0.5:5432/app",
            "jdbc:postgresql://aws-0-us-east-1.pooler.supabase.com:6543/postgres",
            "jdbc:postgresql://localhost.evil.com:5432/app",
            "jdbc:mysql://prod-db/app",
            "not a url",
            ""})
    void anythingElseStopsTheApp(String url) {
        assertThatThrownBy(() -> DevDatabaseGuard.check(url)).isInstanceOf(IllegalStateException.class).hasMessageContaining("local database");
    }

    @Test
    void aMissingUrlStopsTheApp() {
        assertThatThrownBy(() -> DevDatabaseGuard.check(null)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theErrorNeverPrintsTheUrlOrAPasswordInIt() {
        assertThatThrownBy(() -> DevDatabaseGuard.check("jdbc:postgresql://db.example.com:5432/app?user=u&password=s3cret"))
                .hasMessageContaining("db.example.com").hasMessageNotContaining("s3cret");
        assertThat(DevDatabaseGuard.hostOf("jdbc:postgresql://db.example.com:5432/app")).isEqualTo("db.example.com");
    }
}
