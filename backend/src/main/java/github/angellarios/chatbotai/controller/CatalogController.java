package github.angellarios.chatbotai.controller;

import github.angellarios.chatbotai.dto.request.CreateServiceRequest;
import github.angellarios.chatbotai.dto.request.UpdateServiceRequest;
import github.angellarios.chatbotai.dto.response.ServiceResponse;
import github.angellarios.chatbotai.service.CatalogService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** RN-02, RN-05: the admin manages the catalog. Services are disabled, never deleted. */
@RestController
@RequestMapping("/admin/services")
public class CatalogController {

    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public List<ServiceResponse> list() {
        return catalog.listAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ServiceResponse create(@Valid @RequestBody CreateServiceRequest request) {
        return catalog.create(request);
    }

    @PatchMapping("/{id}")
    public ServiceResponse update(@PathVariable Long id, @Valid @RequestBody UpdateServiceRequest request) {
        return catalog.update(id, request);
    }
}
