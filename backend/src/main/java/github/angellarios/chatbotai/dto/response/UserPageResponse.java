package github.angellarios.chatbotai.dto.response;

import java.util.List;

/** @param nextCursor pass it as {@code cursor} to get the next page; null on the last one */
public record UserPageResponse(List<UserResponse> items, String nextCursor) {
}
