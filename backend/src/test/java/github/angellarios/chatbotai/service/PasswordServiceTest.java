package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PasswordServiceTest {

    private final PasswordService passwords = new PasswordService();

    @Test
    void hashesWithArgon2idAndANewSaltEachTime() {
        String a = passwords.hash("Correct-Horse-Battery-9");
        String b = passwords.hash("Correct-Horse-Battery-9");
        assertThat(a).startsWith("$argon2id$").doesNotContain("Correct-Horse").isNotEqualTo(b);
    }

    @Test
    void verifiesOnlyTheRightPassword() {
        String hash = passwords.hash("Correct-Horse-Battery-9");
        assertThat(passwords.verify(hash, "Correct-Horse-Battery-9")).isTrue();
        assertThat(passwords.verify(hash, "correct-horse-battery-9")).isFalse();
        assertThat(passwords.verify(hash, "")).isFalse();
    }

    @Test
    void theDummyCheckAlwaysFailsButDoesTheWork() {
        assertThat(passwords.verifyDummy("anything")).isFalse();
        assertThat(passwords.verifyDummy("Correct-Horse-Battery-9")).isFalse();
    }
}
