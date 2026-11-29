package github.angellarios.chatbotai.service.conversation;

/** A part of the day a customer can ask for in words ("temprano", "en la tarde") instead of a clock time. */
public enum DayPart {
    /** Before noon: "en la mañana", "temprano". */
    MORNING("por la mañana", 0, 12 * 60),
    /** From noon on: "en la tarde", "en la noche", "más tarde". */
    AFTERNOON("por la tarde", 12 * 60, 24 * 60);

    private final String label;
    private final int fromMinutes;
    private final int toMinutes;

    DayPart(String label, int fromMinutes, int toMinutes) {
        this.label = label;
        this.fromMinutes = fromMinutes;
        this.toMinutes = toMinutes;
    }

    /** Whether a time (minutes after midnight) falls in this part of the day. */
    public boolean includes(int minutes) {
        return minutes >= fromMinutes && minutes < toMinutes;
    }

    /** For messages: "por la mañana" or "por la tarde". */
    public String label() {
        return label;
    }
}
