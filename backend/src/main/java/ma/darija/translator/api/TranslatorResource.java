package ma.darija.translator.api;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.SecurityContext;
import ma.darija.translator.AppServices;
import ma.darija.translator.api.dto.InfoResponse;
import ma.darija.translator.api.dto.TranslationRequest;
import ma.darija.translator.api.dto.TranslationResponse;
import ma.darija.translator.api.filter.RateLimited;
import ma.darija.translator.config.AppConfig;
import ma.darija.translator.service.TranslationPrompt;

import java.time.Instant;
import java.util.List;

/**
 * The REST resource required by the project: a translate() business method that accepts text and returns its Darija
 * translation. The resource is protected by the JASPIC HTTP Basic authentication module configured in DarijaServer.
 */
@Path("/translator")
@Produces(MediaType.APPLICATION_JSON)
public final class TranslatorResource {

    private final AppServices services;

    @Inject
    public TranslatorResource(AppServices services) {
        this.services = services;
    }

    @POST
    @Path("/translate")
    @Consumes(MediaType.APPLICATION_JSON)
    @RateLimited
    public TranslationResponse translate(TranslationRequest request) {
        return services.orchestrator().translate(request);
    }

    @GET
    @Path("/info")
    public InfoResponse info(@Context SecurityContext securityContext) {
        AppConfig config = services.config();
        String principal = securityContext.getUserPrincipal() == null
                ? "anonymous"
                : securityContext.getUserPrincipal().getName();
        return new InfoResponse(
                "Darija Translator Service",
                config.version(),
                "LLM-powered RESTful web service translating text to Moroccan Arabic Darija.",
                services.primaryService().providerName(),
                services.primaryService().modelName(),
                TranslationPrompt.VERSION,
                services.fallbackEnabled(),
                config.maxTextLength(),
                config.rateLimitPerMinute(),
                List.of("auto", "English", "French", "Spanish", "Arabic", "German"),
                "ary (Moroccan Darija)",
                "HTTP Basic authentication implemented with a Jakarta Authentication (JASPIC) ServerAuthModule",
                principal,
                "POST /api/translator/translate",
                Instant.now().toString()
        );
    }
}
