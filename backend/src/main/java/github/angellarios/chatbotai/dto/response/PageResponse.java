package github.angellarios.chatbotai.dto.response;

import java.util.List;

/** A keyset page: no offset, so rows added meanwhile cannot make a row appear twice or vanish. */
public record PageResponse<T>(List<T> items, String nextCursor) {
}
