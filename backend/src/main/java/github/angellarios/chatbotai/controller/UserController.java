package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.request.CreateUserRequest;
import github.angellarios.chatbotai.dto.request.ResetPasswordRequest;
import github.angellarios.chatbotai.dto.request.UpdateUserRequest;
import github.angellarios.chatbotai.dto.response.UserPageResponse;
import github.angellarios.chatbotai.dto.response.UserResponse;
import github.angellarios.chatbotai.security.AuthenticatedUser;
import github.angellarios.chatbotai.service.UserService;
import github.angellarios.chatbotai.util.RequestContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** RN-47, RN-53: user management, SUPERADMIN only (enforced in SecurityConfig). */
@RestController
@RequestMapping("/admin/users")
public class UserController {

    private final UserService users;

    public UserController(UserService users) {
        this.users = users;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@AuthenticationPrincipal AuthenticatedUser actor, @Valid @RequestBody CreateUserRequest request,
                               HttpServletRequest http) {
        return users.create(actor.id(), request, RequestContext.from(http));
    }

    @GetMapping
    public UserPageResponse list(@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                 @RequestParam(required = false) @Size(max = 254) String cursor) {
        return users.list(limit, cursor);
    }

    @PatchMapping("/{id}")
    public UserResponse update(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long id,
                               @Valid @RequestBody UpdateUserRequest request, HttpServletRequest http) {
        return users.update(actor.id(), id, request, RequestContext.from(http));
    }

    @PostMapping("/{id}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long id,
                              @Valid @RequestBody ResetPasswordRequest request, HttpServletRequest http) {
        users.resetPassword(actor.id(), id, request, RequestContext.from(http));
    }
}
