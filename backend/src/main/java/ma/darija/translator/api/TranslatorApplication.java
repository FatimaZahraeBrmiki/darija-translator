package ma.darija.translator.api;

import jakarta.ws.rs.ApplicationPath;
import org.glassfish.jersey.internal.inject.AbstractBinder;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.ServerProperties;
import ma.darija.translator.AppServices;
import ma.darija.translator.api.error.ApiExceptionMapper;
import ma.darija.translator.api.error.GenericExceptionMapper;
import ma.darija.translator.api.error.JsonProcessingExceptionMapper;
import ma.darija.translator.api.error.WebApplicationExceptionMapper;
import ma.darija.translator.api.filter.CorsRequestFilter;
import ma.darija.translator.api.filter.CorsResponseFilter;
import ma.darija.translator.api.filter.RateLimitFilter;
import ma.darija.translator.api.filter.RequestLoggingFilter;

/**
 * Explicit Jersey configuration (no classpath scanning) so startup is fast and predictable in the embedded server.
 */
@ApplicationPath("/api")
public final class TranslatorApplication extends ResourceConfig {

    public TranslatorApplication(AppServices services) {
        register(TranslatorResource.class);
        // Keep Jersey's raw-text JSON exception mappers out; JsonProcessingExceptionMapper returns our error model.
        register(org.glassfish.jersey.jackson.JacksonFeature.withoutExceptionMappers());

        register(ApiExceptionMapper.class);
        register(WebApplicationExceptionMapper.class);
        register(JsonProcessingExceptionMapper.class);
        register(GenericExceptionMapper.class);

        register(CorsRequestFilter.class);
        register(CorsResponseFilter.class);
        register(RequestLoggingFilter.class);
        register(RateLimitFilter.class);

        register(new AbstractBinder() {
            @Override
            protected void configure() {
                bind(services).to(AppServices.class);
            }
        });

        property(ServerProperties.WADL_FEATURE_DISABLE, true);
        property("jersey.config.server.tracing.type", "OFF");
    }
}
