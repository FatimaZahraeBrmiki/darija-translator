package ma.darija.translator.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import ma.darija.translator.config.AppConfig;
import ma.darija.translator.util.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Provider for hosted APIs that expose an OpenAI-compatible {@code /chat/completions} endpoint (Groq, OpenRouter,
 * Mistral, Together, and similar services). The base URL and model are configuration, so the provider abstraction is
 * unchanged; no local inference server is required or recommended by this project.
 */
public final class OpenAiCompatibleTranslationService implements TranslationService {

    private static final Logger LOGGER = Logger.getLogger(OpenAiCompatibleTranslationService.class.getName());

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final Duration timeout;
    private final int maxOutputTokens;
    private final int maxAttempts;
    private final HttpClient httpClient;

    public OpenAiCompatibleTranslationService(AppConfig config) {
        this.baseUrl = config.openAiBaseUrl() == null ? "" : config.openAiBaseUrl().replaceAll("/+$", "");
        this.apiKey = config.openAiApiKey();
        this.model = config.openAiModel();
        this.timeout = Duration.ofSeconds(config.llmTimeoutSeconds());
        this.maxOutputTokens = config.llmMaxOutputTokens();
        this.maxAttempts = config.llmMaxAttempts();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(10, config.llmTimeoutSeconds())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public TranslationResult translate(TranslationCommand command) throws TranslationException {
        if (!isAvailable()) {
            throw new TranslationException("OPENAI_BASE_URL and OPENAI_MODEL must be configured");
        }

        ObjectNode payload = Json.mapper().createObjectNode();
        payload.put("model", model);
        payload.put("temperature", 0.3);
        payload.put("top_p", 0.95);
        payload.put("max_tokens", maxOutputTokens);
        payload.put("stream", false);
        ArrayNode messages = payload.putArray("messages");
        messages.addObject().put("role", "system").put("content", TranslationPrompt.SYSTEM);
        messages.addObject().put("role", "user").put("content", TranslationPrompt.userPrompt(command));

        HttpRequest.Builder builder;
        try {
            builder = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            Json.mapper().writeValueAsString(payload), StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new TranslationException("Unable to build the OpenAI-compatible request", e);
        }
        if (apiKey != null && !apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> response = sendWithRetry(builder.build());
        int status = response.statusCode();
        String body = response.body() == null ? "" : response.body();
        if (status < 200 || status >= 300) {
            throw new TranslationException("LLM server error (HTTP " + status + "): " + shortError(body));
        }

        try {
            JsonNode root = Json.mapper().readTree(body);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new TranslationException("LLM server returned no choices");
            }
            JsonNode choice = choices.get(0);
            String finishReason = choice.path("finish_reason").asText("");
            String text = TranslationPrompt.cleanOutput(messageText(choice.path("message").path("content")));
            if ("length".equals(finishReason)) {
                throw new TranslationException("LLM output was truncated (finish_reason=length); "
                        + "raise DARIJA_LLM_MAX_TOKENS");
            }
            if (text.isBlank()) {
                throw new TranslationException("LLM server returned an empty translation");
            }
            if (!TranslationPrompt.isUsable(command.text(), text)) {
                throw new TranslationException("LLM returned unusable output: "
                        + TranslationPrompt.qualityProblem(command.text(), text));
            }
            return new TranslationResult(text, providerName(), modelName(), null, false);
        } catch (TranslationException e) {
            throw e;
        } catch (Exception e) {
            throw new TranslationException("Unable to parse the LLM response", e);
        }
    }

    /** Some OpenAI-compatible servers return the content as an array of text parts instead of a string. */
    private static String messageText(JsonNode content) {
        if (content.isTextual()) {
            return content.asText();
        }
        if (content.isArray()) {
            List<String> parts = new ArrayList<>();
            for (JsonNode part : content) {
                String text = part.path("text").asText(part.asText(""));
                if (!text.isBlank()) {
                    parts.add(text);
                }
            }
            return String.join("", parts);
        }
        return content.asText("");
    }

    private HttpResponse<String> sendWithRetry(HttpRequest request) throws TranslationException {
        TranslationException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(
                        request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status == 429 || status >= 500) {
                    last = new TranslationException("LLM server error (HTTP " + status + "): "
                            + shortError(response.body()));
                    if (attempt < maxAttempts) {
                        long delay = retryDelayMillis(response, attempt);
                        LOGGER.log(Level.INFO, "LLM HTTP " + status + " on attempt " + attempt
                                + ", retrying in " + delay + " ms");
                        sleep(delay);
                        continue;
                    }
                }
                return response;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new TranslationException("LLM request interrupted", e);
            } catch (Exception e) {
                last = new TranslationException("LLM request failed: " + e.getMessage(), e);
                if (attempt < maxAttempts) {
                    sleep(Math.min(8_000L, 600L * (1L << (attempt - 1))));
                }
            }
        }
        throw last == null ? new TranslationException("LLM request failed") : last;
    }

    static long retryDelayMillis(HttpResponse<String> response, int attempt) {
        String retryAfter = response.headers().firstValue("Retry-After").orElse("");
        if (!retryAfter.isBlank()) {
            try {
                return Math.max(0, Math.min(10_000L, (long) (Double.parseDouble(retryAfter.trim()) * 1000)));
            } catch (NumberFormatException ignored) {
                // Fall through to exponential backoff.
            }
        }
        return Math.min(8_000L, 700L * (1L << (attempt - 1)));
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static String shortError(String body) {
        String cleaned = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        if (cleaned.length() > 300) {
            cleaned = cleaned.substring(0, 300) + "...";
        }
        return cleaned.isBlank() ? "no details" : cleaned;
    }

    @Override
    public String providerName() {
        return "openai-compatible";
    }

    @Override
    public String modelName() {
        return model;
    }

    @Override
    public boolean isAvailable() {
        return baseUrl != null && !baseUrl.isBlank() && model != null && !model.isBlank();
    }
}
