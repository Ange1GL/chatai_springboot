package github.angellarios.chatbotai.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * RN-55: while the user still has a temporary password, the only allowed calls are changing it, logging out
 * and asking who they are.
 */
public class PasswordChangeGateFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED = Set.of("/auth/change-password", "/auth/logout", "/auth/me");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user
                && user.mustChangePassword() && !ALLOWED.contains(request.getRequestURI())) {
            SecurityProblemHandler.write(response, HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
                    "You must change your temporary password first");
            return;
        }
        chain.doFilter(request, response);
    }
}
