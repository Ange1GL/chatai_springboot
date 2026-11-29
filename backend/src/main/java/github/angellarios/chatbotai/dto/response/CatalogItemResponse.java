package github.angellarios.chatbotai.dto.response;

/**
 * What a customer (or the AI) may see (RN-01). There is deliberately no duration field: the type makes it
 * impossible to leak it from the customer path.
 */
public record CatalogItemResponse(String code, String name, int priceCents, String currency) {
}
