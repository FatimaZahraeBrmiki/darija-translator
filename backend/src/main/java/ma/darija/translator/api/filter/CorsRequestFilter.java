package ma.darija.translator.api.filter;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;
import ma.darija.translator.AppServices;

import java.io.IOException;

@Provider
@PreMatching
@Singleton
@jakarta.annotation.Priority(Priorities.HEADER_DECORATOR)
public class CorsRequestFilter implements ContainerRequestFilter {

    @Inject
    public CorsRequestFilter(AppServices services) {
        // The CORS policy itself is applied by CorsResponseFilter; no request state is needed here.
    }

    @Override
    public void filter(ContainerRequestContext requestContext) throws IOException {
        if ("OPTIONS".equalsIgnoreCase(requestContext.getMethod())) {
            requestContext.abortWith(Response.noContent().build());
        }
    }
}
