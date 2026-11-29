package github.angellarios.chatbotai.dto.response;

import java.util.List;

/** RN-33: what the model cost, per day and model, and the last 24 hours against the daily budget. */
public record AiUsageResponse(int days, List<Entry> perDay, long tokensLast24Hours, long dailyTokenBudget) {

    /** @param day the day in the shop time zone, as yyyy-MM-dd */
    public record Entry(String day, String model, long inputTokens, long outputTokens, long calls) {
    }
}
