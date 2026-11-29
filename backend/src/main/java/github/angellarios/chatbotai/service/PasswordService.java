package github.angellarios.chatbotai.service;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * RN-48: Argon2id with the OWASP minimum parameters (19 MiB, 2 iterations, 1 lane). Passwords are never
 * logged, returned or stored in any other form.
 */
@Service
public class PasswordService {

    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19_456, 2);
    /** A real hash of a throwaway value, so an unknown email costs the same time as a wrong password. */
    private final String dummyHash = encoder.encode("not-a-real-password-" + System.nanoTime());

    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    public boolean verify(String hash, String rawPassword) {
        return encoder.matches(rawPassword, hash);
    }

    /** Does the same work as {@link #verify} against a hash nobody can match; always false. */
    public boolean verifyDummy(String rawPassword) {
        encoder.matches(rawPassword, dummyHash);
        return false;
    }
}
