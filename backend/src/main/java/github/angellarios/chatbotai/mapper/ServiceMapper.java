package github.angellarios.chatbotai.mapper;

import github.angellarios.chatbotai.dto.request.CreateServiceRequest;
import github.angellarios.chatbotai.dto.response.CatalogItemResponse;
import github.angellarios.chatbotai.dto.response.ServiceResponse;
import github.angellarios.chatbotai.model.ServiceEntity;
import org.springframework.stereotype.Component;

@Component
public class ServiceMapper {

    /** The customer-facing view: name and price only (RN-01). */
    public CatalogItemResponse toCatalogItem(ServiceEntity service) {
        return new CatalogItemResponse(service.getCode(), service.getName(), service.getPriceCents(), service.getCurrency());
    }

    public ServiceResponse toResponse(ServiceEntity service) {
        return new ServiceResponse(
                service.getId(),
                service.getCode(),
                service.getName(),
                service.getPriceCents(),
                service.getCurrency(),
                service.getDurationMinutes(),
                service.isActive(),
                service.getCreatedAt());
    }

    public ServiceEntity toEntity(CreateServiceRequest request) {
        ServiceEntity service = new ServiceEntity();
        service.setCode(request.code());
        service.setName(request.name().trim());
        service.setPriceCents(request.priceCents());
        service.setCurrency(request.currency() == null ? "MXN" : request.currency());
        service.setDurationMinutes(request.durationMinutes().shortValue());
        return service;
    }
}
