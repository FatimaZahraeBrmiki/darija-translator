package ma.darija.translator.api.filter;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.Provider;
import ma.darija.translator.AppServices;
import ma.darija.translator.http.CorsPolicy;

import java.io.IOException;

@Provider
@Singleton
public class CorsResponseFilter implements ContainerResponseFilter {

    private final CorsPolicy corsPolicy;

    @Inject
    public CorsResponseFilter(AppServices services) {
        this.corsPolicy = services.corsPolicy();
    }

    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext)
            throws IOException {
        String origin = requestContext.getHeaderString("Origin");
        String allowed = corsPolicy.allowedOriginValue(origin);
        if (allowed == null) {
            return;
        }
        MultivaluedMap<String, Object> headers = responseContext.getHeaders();
        headers.putSingle("Access-Control-Allow-Origin", allowed);
        headers.putSingle("Access-Control-Allow-Methods", CorsPolicy.ALLOWED_METHODS);
        headers.putSingle("Access-Control-Allow-Headers", CorsPolicy.ALLOWED_HEADERS);
        headers.putSingle("Access-Control-Expose-Headers", CorsPolicy.EXPOSED_HEADERS);
        headers.putSingle("Access-Control-Max-Age", "86400");
        if (!"*".equals(allowed)) {
            headers.add("Vary", "Origin");
        }
        headers.add("Vary", "Access-Control-Request-Method");
        headers.add("Vary", "Access-Control-Request-Headers");
    }
}
