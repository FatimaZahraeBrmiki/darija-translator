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

class GeminiTranslationServiceTest {

    private MockHttpServer server;

    @BeforeEach
    void start() throws Exception {
        server = new MockHttpServer();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private AppConfig config(String apiKey, int thinkingBudget) {
        return new AppConfig(
                "127.0.0.1", 0, "test:secret", 400, 16, 0, "*",
                "gemini", apiKey, "gemini-2.5-flash", server.baseUrl() + "/v1beta",
                thinkingBudget, 2048, 2, "", "", "test-model", 10, false, "test");
    }

    private static String candidate(String text) {
        return "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":"
                + Json.mapper().getNodeFactory().textNode(text) + "}]}}]}";
    }

    private TranslationResult translate(AppConfig config, String text) throws TranslationException {
        return new GeminiTranslationService(config).translate(new TranslationCommand(text, "English", "ary"));
    }

    @Test
    void sendsThePromptConfigAndKeyHeader() throws Exception {
        server.enqueue(200, candidate("السلام عليكم"));
        TranslationResult result = translate(config("secret-key", 512), "Hello");

        assertEquals("السلام عليكم", result.translation());
        assertEquals("gemini", result.provider());
        assertEquals("gemini-2.5-flash", result.model());

        MockHttpServer.Request request = server.requests().get(0);
        assertTrue(request.path().endsWith("/models/gemini-2.5-flash:generateContent"), request.path());
        assertFalse(request.path().contains("secret-key"), "the API key must not be in the URL");
        assertEquals("secret-key", request.header("x-goog-api-key"));

        JsonNode body = Json.mapper().readTree(request.body());
        assertTrue(body.path("systemInstruction").path("parts").get(0).path("text").asText()
                .contains("Moroccan"));
        assertTrue(body.path("contents").get(0).path("parts").get(0).path("text").asText()
                .contains("Hello"));
        JsonNode generation = body.path("generationConfig");
        assertEquals(0.3, generation.path("temperature").asDouble(), 0.0001);
        assertEquals(2048, generation.path("maxOutputTokens").asInt());
        assertEquals(512, generation.path("thinkingConfig").path("thinkingBudget").asInt());
        assertEquals(4, body.path("safetySettings").size());
    }

    @Test
    void retriesRateLimitsHonouringRetryAfter() throws Exception {
        server.enqueue(429, "{\"error\":{\"message\":\"quota\"}}", Map.of("Retry-After", "0"))
                .enqueue(200, candidate("مرحبا"));
        TranslationResult result = translate(config("key", 0), "Hello");
        assertEquals("مرحبا", result.translation());
        assertEquals(2, server.requests().size());
    }

    @Test
    void stripsPreambleAndQuotesFromTheModelOutput() throws Exception {
        server.enqueue(200, candidate("Here is the translation:\n\"السلام عليكم\""));
        assertEquals("السلام عليكم", translate(config("key", 0), "Hello").translation());
    }

    @Test
    void skipsInternalThoughtParts() throws Exception {
        server.enqueue(200, "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":["
                + "{\"text\":\"internal reasoning\",\"thought\":true},"
                + "{\"text\":\"أهلا بيك\"}]}}]}");
        assertEquals("أهلا بيك", translate(config("key", 0), "Welcome").translation());
    }

    @Test
    void rejectsTruncatedOutput() {
        server.enqueue(200, "{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":"
                + "[{\"text\":\"السلام\"}]}}]}");
        TranslationException error = assertThrows(TranslationException.class,
                () -> translate(config("key", 0), "Hello"));
        assertTrue(error.getMessage().contains("truncated"), error.getMessage());
    }

    @Test
    void rejectsSafetyBlocks() {
        server.enqueue(200, "{\"candidates\":[{\"finishReason\":\"SAFETY\",\"content\":{\"parts\":[]}}]}");
        TranslationException error = assertThrows(TranslationException.class,
                () -> translate(config("key", 0), "Something"));
        assertTrue(error.getMessage().contains("blocked"), error.getMessage());
    }

    @Test
    void rejectsAnEchoOfTheEnglishSource() {
        server.enqueue(200, candidate("Hello"));
        TranslationException error = assertThrows(TranslationException.class,
                () -> translate(config("key", 0), "Hello"));
        assertTrue(error.getMessage().contains("unusable"), error.getMessage());
    }

    @Test
    void rejectsPartialOutputThatCannotBeUsed() {
        server.enqueue(200, "{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[]}}]}");
        assertThrows(TranslationException.class, () -> translate(config("key", 0), "Hello"));
    }

    @Test
    void failsFastWithoutAnApiKey() {
        assertThrows(TranslationException.class, () -> translate(config("", 0), "Hello"));
        assertTrue(server.requests().isEmpty());
    }

    @Test
    void fallsBackToAnotherModelWhenTheConfiguredOneIsRetired() throws Exception {
        server.enqueue(404, "{\"error\":{\"code\":404,\"message\":\"This model models/gemini-2.5-flash is no "
                        + "longer available to new users. Please update your code.\"}}")
                .enqueue(200, candidate("واش ممكن شي كاس ديال الماء عافاك؟"));

        TranslationResult result = translate(config("key", 512), "Can I have a glass of water, please?");

        assertEquals("واش ممكن شي كاس ديال الماء عافاك؟", result.translation());
        assertEquals("gemini-3.5-flash-lite", result.model(), "the response must report the model that actually worked");
        assertEquals(2, server.requests().size());
        assertTrue(server.requests().get(1).path().endsWith("/models/gemini-3.5-flash-lite:generateContent"),
                server.requests().get(1).path());
    }

    @Test
    void doesNotSwitchModelsWhenTheApiKeyIsInvalid() {
        server.enqueue(400, "{\"error\":{\"code\":400,\"message\":\"API key not valid. Please pass a valid API key.\"}}");
        assertThrows(TranslationException.class, () -> translate(config("bad", 0), "Hello"));
        assertEquals(1, server.requests().size(), "a bad key must fail fast, not try every model");
    }

    @Test
    void retriesWithoutThinkingWhenAModelRejectsIt() throws Exception {
        server.enqueue(400, "{\"error\":{\"message\":\"thinkingConfig is not supported\"}}")
                .enqueue(200, candidate("واخا"));
        assertEquals("واخا", translate(config("key", 512), "Okay").translation());
        assertEquals(2, server.requests().size());
        JsonNode second = Json.mapper().readTree(server.requests().get(1).body());
        assertTrue(second.path("generationConfig").path("thinkingConfig").isMissingNode());
    }
}
