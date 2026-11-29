package github.angellarios.chatbotai.util;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;

/** Who is calling, for the audit trail and the token records. Built by controllers; services never see HTTP types. */
public record RequestContext(InetAddress ip, String userAgent) {

    private static final int MAX_USER_AGENT = 300;

    public static RequestContext from(HttpServletRequest request) {
        InetAddress ip = null;
        String remote = request.getRemoteAddr();
        if (remote != null) {
            try {
                ip = InetAddress.ofLiteral(remote);
            } catch (IllegalArgumentException ignored) {
                // not an IP literal: leave it out rather than fail the request
            }
        }
        String userAgent = request.getHeader("User-Agent");
        if (userAgent != null && userAgent.length() > MAX_USER_AGENT) {
            userAgent = userAgent.substring(0, MAX_USER_AGENT);
        }
        return new RequestContext(ip, userAgent);
    }

    public static RequestContext none() {
        return new RequestContext(null, null);
    }
}
