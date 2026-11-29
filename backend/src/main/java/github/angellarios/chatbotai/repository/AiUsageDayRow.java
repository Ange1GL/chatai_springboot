package github.angellarios.chatbotai.repository;

/** One row of {@link AiUsageRepository#perDayAndModel}. */
public interface AiUsageDayRow {

    String getDay();

    String getModel();

    long getInputTokens();

    long getOutputTokens();

    long getCalls();
}
