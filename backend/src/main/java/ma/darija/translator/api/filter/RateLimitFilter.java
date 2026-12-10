package ma.darija.translator.api.filter;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.Provider;
import ma.darija.translator.AppServices;
import ma.darija.translator.api.dto.ErrorResponse;
import ma.darija.translator.api.error.ErrorSupport;
import ma.darija.translator.http.RateLimiter;

import java.io.IOException;
import java.security.Principal;

@Provider
@RateLimited
@Singleton
@Priority(Priorities.AUTHORIZATION)
public class RateLimitFilter implements ContainerRequestFilter, ContainerResponseFilter {

    private static final String DECISION_PROPERTY = "darija.rateLimitDecision";

    private final AppServices services;

    @Context
    private UriInfo uriInfo;

    @Context
    private HttpServletRequest httpRequest;

    @Inject
    public RateLimitFilter(AppServices services) {
        this.services = services;
    }

    @Override
    public void filter(ContainerRequestContext requestContext) throws IOException {
        Principal principal = requestContext.getSecurityContext().getUserPrincipal();
        String key = principal == null ? "anonymous" : principal.getName();
        RateLimiter.Decision decision = services.rateLimiter().check(key);
        requestContext.setProperty(DECISION_PROPERTY, decision);
        services.rateLimiter().cleanup();

        if (!decision.allowed()) {
            ErrorResponse error = ErrorSupport.error(429, "Too Many Requests", "RATE_LIMITED",
                    "Translation rate limit exceeded. Please retry in " + decision.retryAfterSeconds() + " seconds.",
                    uriInfo, httpRequest);
            requestContext.abortWith(Response.status(429)
                    .header("Retry-After", decision.retryAfterSeconds())
                    .type(MediaType.APPLICATION_JSON_TYPE.withCharset("UTF-8"))
                    .entity(error)
                    .build());
        }
    }

    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext)
            throws IOException {
        Object value = requestContext.getProperty(DECISION_PROPERTY);
        if (!(value instanceof RateLimiter.Decision decision) || decision.remaining() < 0) {
            return;
        }
        responseContext.getHeaders().putSingle("X-RateLimit-Limit", services.rateLimiter().limitPerMinute());
        responseContext.getHeaders().putSingle("X-RateLimit-Remaining", decision.remaining());
    }
}
