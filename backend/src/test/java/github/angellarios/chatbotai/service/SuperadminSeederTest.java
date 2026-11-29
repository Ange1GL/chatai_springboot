package github.angellarios.chatbotai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import github.angellarios.chatbotai.config.SuperadminSeedProperties;
import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.model.UserRole;
import github.angellarios.chatbotai.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SuperadminSeederTest {

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordService passwords = mock(PasswordService.class);

    @Test
    void createsTheFirstSuperadminWithATemporaryPassword() {
        when(users.existsByRole(UserRole.SUPERADMIN)).thenReturn(false);
        when(passwords.hash("Correct-Horse-Battery-9")).thenReturn("hashed");
        new SuperadminSeeder(new SuperadminSeedProperties(" Boss@Example.com ", "Correct-Horse-Battery-9", null), users, passwords).run(null);

        ArgumentCaptor<UserEntity> saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("boss@example.com");
        assertThat(saved.getValue().getRole()).isEqualTo(UserRole.SUPERADMIN);
        assertThat(saved.getValue().isMustChangePassword()).isTrue();
        assertThat(saved.getValue().getPasswordHash()).isEqualTo("hashed");
    }

    @Test
    void doesNothingWhenASuperadminAlreadyExists() {
        when(users.existsByRole(UserRole.SUPERADMIN)).thenReturn(true);
        new SuperadminSeeder(new SuperadminSeedProperties("boss@example.com", "Correct-Horse-Battery-9", "Boss"), users, passwords).run(null);
        verify(users, never()).save(any());
    }

    @Test
    void refusesAShortOrMissingPassword() {
        when(users.existsByRole(UserRole.SUPERADMIN)).thenReturn(false);
        assertThatThrownBy(() -> new SuperadminSeeder(new SuperadminSeedProperties("boss@example.com", "short", null), users, passwords).run(null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SuperadminSeeder(new SuperadminSeedProperties("boss@example.com", null, null), users, passwords).run(null))
                .isInstanceOf(IllegalStateException.class);
        verify(users, never()).save(any());
    }
}
