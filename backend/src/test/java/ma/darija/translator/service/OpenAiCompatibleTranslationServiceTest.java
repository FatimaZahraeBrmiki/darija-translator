package ma.darija.translator.service;

import com.fasterxml.jackson.databind.JsonNode;
import ma.darija.translator.config.AppConfig;
import ma.darija.translator.support.MockHttpServer;
import ma.darija.translator.util.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenAiCompatibleTranslationServiceTest {

    private MockHttpServer server;

    @BeforeEach
    void start() throws Exception {
        server = new MockHttpServer();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private AppConfig config(String apiKey) {
        return new AppConfig(
                "127.0.0.1", 0, "test:secret", 400, 16, 0, "*",
                "openai", "", "gemini-2.5-flash", "https://generativelanguage.googleapis.com/v1beta",
                0, 1024, 2, server.baseUrl() + "/v1", apiKey, "test-model", 10, false, "test");
    }

    private static String completion(String content, String finishReason) {
        return "{\"choices\":[{\"finish_reason\":\"" + finishReason + "\",\"message\":{\"content\":"
                + Json.mapper().getNodeFactory().textNode(content) + "}}]}";
    }

    private TranslationResult translate(AppConfig config, String text) throws TranslationException {
        return new OpenAiCompatibleTranslationService(config)
                .translate(new TranslationCommand(text, "English", "ary"));
    }

    @Test
    void sendsTheSystemPromptAndBearerToken() throws Exception {
        server.enqueue(200, completion("السلام عليكم", "stop"));
        TranslationResult result = translate(config("secret"), "Hello");
        assertEquals("السلام عليكم", result.translation());
        assertEquals("openai-compatible", result.provider());

        MockHttpServer.Request request = server.requests().get(0);
        assertEquals("/v1/chat/completions", request.path());
        assertEquals("Bearer secret", request.header("Authorization"));
        JsonNode body = Json.mapper().readTree(request.body());
        assertEquals("test-model", body.path("model").asText());
        assertEquals("system", body.path("messages").get(0).path("role").asText());
        assertTrue(body.path("messages").get(0).path("content").asText().contains("Moroccan"));
        assertEquals(1024, body.path("max_tokens").asInt());
        assertEquals(0.3, body.path("temperature").asDouble(), 0.0001);
    }

    @Test
    void acceptsArrayContentParts() throws Exception {
        server.enqueue(200, "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":["
                + "{\"type\":\"text\",\"text\":\"مرحبا\"},{\"type\":\"text\",\"text\":\" بيك\"}]}}]}");
        assertEquals("مرحبا بيك", translate(config("key"), "Welcome").translation());
    }

    @Test
    void retriesServerErrors() throws Exception {
        server.enqueue(500, "{\"error\":\"temporary\"}", Map.of("Retry-After", "0"))
                .enqueue(200, completion("واخا", "stop"));
        assertEquals("واخا", translate(config("key"), "Okay").translation());
        assertEquals(2, server.requests().size());
    }

    @Test
    void rejectsTruncatedOutput() {
        server.enqueue(200, completion("السلام", "length"));
        TranslationException error = assertThrows(TranslationException.class,
                () -> translate(config("key"), "Hello"));
        assertTrue(error.getMessage().contains("truncated"), error.getMessage());
    }

    @Test
    void rejectsTransliteration() {
        server.enqueue(200, completion("Salam alikoum", "stop"));
        assertThrows(TranslationException.class, () -> translate(config("key"), "Hello"));
    }

    @Test
    void worksWithoutAnApiKeyForLocalGateways() throws Exception {
        server.enqueue(200, completion("أهلا", "stop"));
        assertEquals("أهلا", translate(config(""), "Hello").translation());
        assertEquals("", server.requests().get(0).header("Authorization"));
    }

    @Test
    void requiresABaseUrlAndModel() {
        AppConfig config = new AppConfig(
                "127.0.0.1", 0, "test:secret", 400, 16, 0, "*",
                "openai", "", "gemini-2.5-flash", "https://generativelanguage.googleapis.com/v1beta",
                0, 1024, 2, "", "", "", 10, false, "test");
        assertFalse(new OpenAiCompatibleTranslationService(config).isAvailable());
        assertThrows(TranslationException.class, () -> translate(config, "Hello"));
    }
}
