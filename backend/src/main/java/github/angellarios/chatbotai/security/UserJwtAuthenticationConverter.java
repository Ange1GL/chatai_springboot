package github.angellarios.chatbotai.security;

import github.angellarios.chatbotai.model.UserEntity;
import github.angellarios.chatbotai.repository.UserRepository;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Turns a valid access token into the current user. The user is read from the database on every request, so
 * disabling a user or changing their profile takes effect at once, not when the 15-minute token expires (RN-53).
 */
public class UserJwtAuthenticationConverter implements Converter<Jwt, UsernamePasswordAuthenticationToken> {

    private final UserRepository users;

    public UserJwtAuthenticationConverter(UserRepository users) {
        this.users = users;
    }

    @Override
    public UsernamePasswordAuthenticationToken convert(Jwt jwt) {
        UserEntity user = findActiveUser(jwt.getSubject());
        AuthenticatedUser principal = new AuthenticatedUser(
                user.getId(), user.getEmail(), user.getFullName(), user.getRole(), user.isMustChangePassword());
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
        return UsernamePasswordAuthenticationToken.authenticated(principal, jwt.getTokenValue(), authorities);
    }

    private UserEntity findActiveUser(String subject) {
        try {
            return users.findById(Long.valueOf(subject)).filter(UserEntity::isActive)
                    .orElseThrow(() -> invalid("User not found or disabled"));
        } catch (NumberFormatException e) {
            throw invalid("Malformed subject");
        }
    }

    private static OAuth2AuthenticationException invalid(String description) {
        return new OAuth2AuthenticationException(new OAuth2Error("invalid_token", description, null));
    }
}

