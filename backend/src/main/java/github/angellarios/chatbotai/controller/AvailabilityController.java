package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.response.AvailabilityResponse;
import github.angellarios.chatbotai.service.AvailabilityService;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets the admin see what the bot would offer. The bot itself calls AvailabilityService directly, never this
 * endpoint.
 */
@RestController
@RequestMapping("/admin/availability")
public class AvailabilityController {

    private final AvailabilityService availability;

    public AvailabilityController(AvailabilityService availability) {
        this.availability = availability;
    }

    @GetMapping
    public AvailabilityResponse list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$", message = "Use the service code, for example HAIRCUT") String service) {
        return availability.describe(service, date);
    }
}
