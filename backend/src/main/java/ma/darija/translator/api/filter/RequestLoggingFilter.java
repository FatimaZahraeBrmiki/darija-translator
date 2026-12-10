package ma.darija.translator.api.filter;

import jakarta.annotation.Priority;
import jakarta.inject.Singleton;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;
import ma.darija.translator.api.error.ErrorSupport;

import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.regex.Pattern;

@Provider
@Singleton
@Priority(Priorities.USER)
public class RequestLoggingFilter implements ContainerRequestFilter, ContainerResponseFilter {

    private static final Logger LOGGER = Logger.getLogger(RequestLoggingFilter.class.getName());
    private static final Pattern SAFE_REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final String START_PROPERTY = "darija.requestStartNanos";

    @Context
    private HttpServletRequest httpRequest;

    @Override
    public void filter(ContainerRequestContext requestContext) throws IOException {
        String supplied = requestContext.getHeaderString("X-Request-Id");
        String requestId = supplied != null && SAFE_REQUEST_ID.matcher(supplied).matches()
                ? supplied
                : UUID.randomUUID().toString();
        requestContext.setProperty(ErrorSupport.REQUEST_ID_ATTRIBUTE, requestId);
        requestContext.setProperty(START_PROPERTY, System.nanoTime());
        if (httpRequest != null) {
            httpRequest.setAttribute(ErrorSupport.REQUEST_ID_ATTRIBUTE, requestId);
        }
    }

    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext)
            throws IOException {
        Object id = requestContext.getProperty(ErrorSupport.REQUEST_ID_ATTRIBUTE);
        String requestId = id == null ? UUID.randomUUID().toString() : id.toString();
        responseContext.getHeaders().putSingle("X-Request-Id", requestId);
        responseContext.getHeaders().putSingle("X-Content-Type-Options", "nosniff");
        responseContext.getHeaders().putSingle("Referrer-Policy", "no-referrer");
        responseContext.getHeaders().putSingle("Cache-Control", "no-store");

        Object start = requestContext.getProperty(START_PROPERTY);
        long durationMs = start instanceof Long startNanos
                ? (System.nanoTime() - startNanos) / 1_000_000L
                : 0L;
        String method = requestContext.getMethod();
        String path = requestContext.getUriInfo().getPath();
        int status = responseContext.getStatus();
        String user = "anonymous";
        if (httpRequest != null) {
            Principal principal = httpRequest.getUserPrincipal();
            if (principal != null) {
                user = principal.getName();
            }
        }
        String logUser = user;
        LOGGER.info(() -> method + " /" + path + " -> " + status + " in " + durationMs + " ms"
                + " user=" + logUser + " requestId=" + requestId);
    }
}
