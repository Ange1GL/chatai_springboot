package github.angellarios.chatbotai.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * @param expiresIn lifetime of the access token, in seconds. The tokens themselves are null (and left out of the JSON) when they
 *                  travel in HttpOnly cookies instead of the body.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenResponse(String accessToken, String refreshToken, long expiresIn) {

    /** The same response without the tokens: they are in the cookies, and a token in a body is a token JavaScript can read. */
    public TokenResponse withoutTokens() {
        return new TokenResponse(null, null, expiresIn);
    }

    /** Responses are logged with toString() at DEBUG: tokens stay out. */
    @Override
    public String toString() {
        return "TokenResponse[accessToken=***, refreshToken=***, expiresIn=" + expiresIn + "]";
    }
}
