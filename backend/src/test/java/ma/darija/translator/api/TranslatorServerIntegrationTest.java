package ma.darija.translator.api;

import com.fasterxml.jackson.databind.JsonNode;
import ma.darija.translator.DarijaServer;
import ma.darija.translator.TestConfigs;
import ma.darija.translator.config.AppConfig;
import ma.darija.translator.util.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslatorServerIntegrationTest {

    private static DarijaServer server;
    private static HttpClient client;
    private static String baseUrl;

    @BeforeAll
    static void startServer() throws Exception {
        AppConfig config = TestConfigs.appConfig("offline", true);
        server = DarijaServer.start(config, 0);
        baseUrl = "http://127.0.0.1:" + server.port();
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.close();
        }
    }

    private static String basic(String username, String password) {
        return "Basic " + Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    private static HttpResponse<String> request(String method, String path, String body,
                                                String authorization, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json");
        if (authorization != null) {
            builder.header("Authorization", authorization);
        }
        for (int i = 0; i + 1 < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static JsonNode json(HttpResponse<String> response) throws Exception {
        return Json.mapper().readTree(response.body());
    }

    @Test
    void healthIsPublic() throws Exception {
        HttpResponse<String> response = request("GET", "/health", null, null);
        assertEquals(200, response.statusCode());
        JsonNode body = json(response);
        assertEquals("UP", body.path("status").asText());
        assertEquals("darija-prompt-v3", body.path("translation").path("promptVersion").asText());
        assertTrue(body.path("translation").path("available").asBoolean());
    }

    @Test
    void translateRejectsAnonymousRequests() throws Exception {
        HttpResponse<String> response = request("POST", "/api/translator/translate",
                "{\"text\":\"Good morning\"}", null);
        assertEquals(401, response.statusCode());
        assertTrue(response.headers().firstValue("WWW-Authenticate").orElse("").startsWith("Basic "));
        assertEquals("UNAUTHORIZED", json(response).path("code").asText());
    }

    @Test
    void translateRejectsInvalidCredentials() throws Exception {
        HttpResponse<String> response = request("POST", "/api/translator/translate",
                "{\"text\":\"Good morning\"}", basic("test", "wrong"));
        assertEquals(401, response.statusCode());
    }

    @Test
    void translateReturnsDarijaWithValidCredentials() throws Exception {
        HttpResponse<String> response = request("POST", "/api/translator/translate",
                "{\"text\":\"Good morning\"}", basic("test", "secret"));
        assertEquals(200, response.statusCode());
        JsonNode body = json(response);
        assertTrue(body.path("translation").asText().contains("صباح"));
        assertEquals("ary", body.path("targetLanguage").asText());
        assertEquals("offline-demo", body.path("provider").asText());
        assertFalse(body.path("translation").asText().isBlank());
    }

    @Test
    void infoExposesTheAuthenticatedUser() throws Exception {
        HttpResponse<String> response = request("GET", "/api/translator/info", null, basic("test", "secret"));
        assertEquals(200, response.statusCode());
        JsonNode body = json(response);
        assertEquals("test", body.path("authenticatedAs").asText());
        assertEquals("offline-demo", body.path("provider").asText());
        assertEquals("darija-prompt-v3", body.path("promptVersion").asText());
    }

    @Test
    void offlineOutputIsClearlyMarkedAsNotLlmQuality() throws Exception {
        HttpResponse<String> response = request("POST", "/api/translator/translate",
                "{\"text\":\"Break a leg!\"}", basic("test", "secret"));
        assertEquals(200, response.statusCode());
        JsonNode body = json(response);
        assertEquals("الله يعاون!", body.path("translation").asText());
        assertTrue(body.path("notice").asText().contains("not LLM translation"));
        assertFalse(body.path("fallback").asBoolean());
    }

    @Test
    void repeatedTranslationsAreServedFromTheCache() throws Exception {
        HttpResponse<String> first = request("POST", "/api/translator/translate",
                "{\"text\":\"Long time no see\"}", basic("test", "secret"));
        HttpResponse<String> second = request("POST", "/api/translator/translate",
                "{\"text\":\"Long time no see\"}", basic("test", "secret"));
        assertEquals(200, first.statusCode());
        assertFalse(json(first).path("cached").asBoolean());
        assertTrue(json(second).path("cached").asBoolean());
    }

    @Test
    void preflightIsAllowedWithoutCredentials() throws Exception {
        HttpResponse<String> response = request("OPTIONS", "/api/translator/translate", null, null,
                "Origin", "chrome-extension://abcdefghijklmnop",
                "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "authorization,content-type");
        assertEquals(204, response.statusCode());
        assertEquals("*", response.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
        assertTrue(response.headers().firstValue("Access-Control-Allow-Headers").orElse("").contains("Authorization"));
    }

    @Test
    void validationErrorsUseTheJsonErrorModel() throws Exception {
        HttpResponse<String> response = request("POST", "/api/translator/translate",
                "{\"text\":\"\"}", basic("test", "secret"));
        assertEquals(400, response.statusCode());
        JsonNode body = json(response);
        assertEquals("EMPTY_TEXT", body.path("code").asText());
        assertFalse(body.path("requestId").asText().isBlank());
    }

    @Test
    void malformedJsonUsesTheJsonErrorModel() throws Exception {
        HttpResponse<String> response = request("POST", "/api/translator/translate",
                "{not json", basic("test", "secret"));
        assertEquals(400, response.statusCode());
        assertEquals("INVALID_JSON", json(response).path("code").asText());
    }

    @Test
    void unknownApiRouteIsAJson404() throws Exception {
        HttpResponse<String> response = request("GET", "/api/does-not-exist", null, basic("test", "secret"));
        assertEquals(404, response.statusCode());
        assertEquals("NOT_FOUND", json(response).path("code").asText());
    }

    @Test
    void securityHeadersArePresent() throws Exception {
        HttpResponse<String> response = request("POST", "/api/translator/translate",
                "{\"text\":\"Hello\"}", basic("test", "secret"));
        assertEquals(200, response.statusCode());
        assertFalse(response.headers().firstValue("X-Request-Id").orElse("").isBlank());
        assertEquals("nosniff", response.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
    }
}
