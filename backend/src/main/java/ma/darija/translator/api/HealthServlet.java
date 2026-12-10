package ma.darija.translator.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ma.darija.translator.AppServices;
import ma.darija.translator.service.TranslationPrompt;
import ma.darija.translator.util.Json;

import java.io.IOException;
import java.time.Instant;

/**
 * Public liveness/readiness endpoint. It intentionally exposes no secrets and does not require authentication.
 */
public final class HealthServlet extends HttpServlet {

    private final AppServices services;

    public HealthServlet(AppServices services) {
        this.services = services;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        services.corsPolicy().apply(response, request.getHeader("Origin"));

        ObjectNode root = Json.mapper().createObjectNode();
        root.put("status", "UP");
        root.put("service", "darija-translator-service");
        root.put("version", services.config().version());
        root.put("timestamp", Instant.now().toString());
        root.put("authentication", "HTTP Basic (JASPIC)");
        ObjectNode translation = root.putObject("translation");
        translation.put("provider", services.primaryService().providerName());
        translation.put("model", services.primaryService().modelName());
        translation.put("promptVersion", TranslationPrompt.VERSION);
        translation.put("available", services.primaryService().isAvailable());
        translation.put("offlineFallback", services.fallbackEnabled());
        root.put("cacheEntries", services.cache().size());
        Json.mapper().writeValue(response.getWriter(), root);
    }
}
