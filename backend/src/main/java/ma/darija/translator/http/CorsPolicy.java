package ma.darija.translator.http;

import jakarta.servlet.http.HttpServletResponse;
import ma.darija.translator.config.AppConfig;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * CORS policy shared by the JASPIC module (authentication errors happen before Jersey filters) and Jersey filters.
 */
public final class CorsPolicy {

    public static final String ALLOWED_METHODS = "GET, POST, OPTIONS";
    public static final String ALLOWED_HEADERS = "Authorization, Content-Type, Accept, X-Request-Id";
    public static final String EXPOSED_HEADERS = "X-Request-Id, X-RateLimit-Limit, X-RateLimit-Remaining, Retry-After";

    private final boolean allowAll;
    private final Set<String> allowedOrigins;

    private CorsPolicy(boolean allowAll, Set<String> allowedOrigins) {
        this.allowAll = allowAll;
        this.allowedOrigins = Set.copyOf(allowedOrigins);
    }

    public static CorsPolicy fromConfig(AppConfig config) {
        return new CorsPolicy(config.corsAllowAll(), new LinkedHashSet<>(config.corsOriginList()));
    }

    public boolean isAllowed(String origin) {
        return origin != null && !origin.isBlank() && (allowAll || allowedOrigins.contains(origin));
    }

    public String allowedOriginValue(String origin) {
        if (!isAllowed(origin)) {
            return null;
        }
        return allowAll ? "*" : origin;
    }

    public void apply(HttpServletResponse response, String origin) {
        String allowed = allowedOriginValue(origin);
        if (allowed == null) {
            return;
        }
        response.setHeader("Access-Control-Allow-Origin", allowed);
        response.setHeader("Access-Control-Allow-Methods", ALLOWED_METHODS);
        response.setHeader("Access-Control-Allow-Headers", ALLOWED_HEADERS);
        response.setHeader("Access-Control-Expose-Headers", EXPOSED_HEADERS);
        response.setHeader("Access-Control-Max-Age", "86400");
        if (!allowAll) {
            response.addHeader("Vary", "Origin");
        }
        response.addHeader("Vary", "Access-Control-Request-Method");
        response.addHeader("Vary", "Access-Control-Request-Headers");
    }
}
