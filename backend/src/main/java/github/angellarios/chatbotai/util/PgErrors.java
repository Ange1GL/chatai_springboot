package github.angellarios.chatbotai.util;

import java.sql.SQLException;

/** Reads the PostgreSQL error code (SQLSTATE) out of whatever Spring and Hibernate wrapped it in. */
public final class PgErrors {

    /** {@code exclusion_violation}: raised by the no-overlap constraint (RN-23, RN-24). */
    public static final String EXCLUSION_VIOLATION = "23P01";
    /** {@code deadlock_detected}: a safety net; the agenda lock is what prevents it. */
    public static final String DEADLOCK_DETECTED = "40P01";

    private PgErrors() {
    }

    public static boolean hasState(Throwable error, String sqlState) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && sqlState.equals(sql.getSQLState())) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }
}
