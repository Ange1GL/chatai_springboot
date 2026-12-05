package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.request.BlockCustomerRequest;
import github.angellarios.chatbotai.dto.response.BlockedEntryResponse;
import github.angellarios.chatbotai.dto.response.BlockedPageResponse;
import github.angellarios.chatbotai.security.AuthenticatedUser;
import github.angellarios.chatbotai.service.BlacklistService;
import jakarta.validation.Valid;
import github.angellarios.chatbotai.util.PhoneNumbers;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** RN-40, RN-51: the admin (and the superadmin, who inherits) manages the blocked numbers. All audited. */
@RestController
@RequestMapping("/admin/blacklist")
public class BlacklistController {

    private final BlacklistService blacklist;

    public BlacklistController(BlacklistService blacklist) {
        this.blacklist = blacklist;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BlockedEntryResponse block(@AuthenticationPrincipal AuthenticatedUser actor, @Valid @RequestBody BlockCustomerRequest request) {
        return blacklist.block(actor.id(), request);
    }

    @GetMapping
    public BlockedPageResponse list(
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam(required = false) @Pattern(regexp = PhoneNumbers.CURSOR_REGEX, message = "Invalid cursor") String cursor) {
        return blacklist.list(limit, cursor);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long id) {
        blacklist.unblock(actor.id(), id);
    }
}
