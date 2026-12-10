package ma.darija.translator.service;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Google Gemini generateContent provider, using only the JDK HTTP client.
 *
 * <p>Quality-critical details:</p>
 * <ul>
 *   <li>the full Darija prompt is sent as {@code systemInstruction};</li>
 *   <li>thinking is budgeted explicitly (Gemini 2.5 Flash spends output tokens on internal reasoning by default,
 *       which silently truncated translations when the old 2048-token cap was used);</li>
 *   <li>safety filters are relaxed to {@code BLOCK_ONLY_HIGH} because the service translates existing user text
 *       (informal, slang and emotional content) rather than generating new content;</li>
 *   <li>rate limits and 5xx responses are retried with exponential backoff, honouring {@code Retry-After} and the
 *       {@code retryDelay} field that Gemini returns on HTTP 429;</li>
 *   <li>empty, truncated, echoed, transliterated or meta output is rejected instead of being cached and shown.</li>
 * </ul>
 */
public final class GeminiTranslationService implements TranslationService {

    private static final Logger LOGGER = Logger.getLogger(GeminiTranslationService.class.getName());
    private static final List<String> BLOCKING_FINISH_REASONS =
            List.of("SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "RECITATION", "SPII");

    /**
     * Google retires model ids for new API keys with HTTP 404 ("no longer available to new users"), which used to
     * knock the whole service back to the offline phrasebook. The configured model is always tried first; these are
     * tried in order when it is missing, and the first one that works is remembered for later requests.
     */
    private static final List<String> FALLBACK_MODELS = List.of(
            "gemini-3.5-flash-lite",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash",
            "gemini-flash-latest");

    private final String apiKey;
    private final String model;
    private final String endpoint;
    private final Duration timeout;
    private final int maxOutputTokens;
    private final int thinkingBudget;
    private final int maxAttempts;
    private final HttpClient httpClient;
    private final java.util.concurrent.atomic.AtomicReference<String> activeModel = new java.util.concurrent.atomic.AtomicReference<>();

    public GeminiTranslationService(AppConfig config) {
        this.apiKey = config.geminiApiKey();
        this.model = config.geminiModel();
        this.endpoint = config.geminiEndpoint().replaceAll("/+$", "");
        this.timeout = Duration.ofSeconds(config.llmTimeoutSeconds());
        this.maxOutputTokens = config.llmMaxOutputTokens();
        this.thinkingBudget = config.geminiThinkingBudget();
        this.maxAttempts = config.llmMaxAttempts();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(10, config.llmTimeoutSeconds())))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public TranslationResult translate(TranslationCommand command) throws TranslationException {
        if (!isAvailable()) {
            throw new TranslationException("Gemini API key is not configured");
        }

        TranslationException lastFailure = null;
        boolean answered = false;
        for (String candidate : modelCandidates()) {
            String modelId = stripModelsPrefix(candidate);
            boolean thinking = supportsThinking(modelId) && thinkingBudget >= 0;
            ObjectNode payload = buildPayload(command, maxOutputTokens, thinkingBudget, thinking);

            HttpResponse<String> response = sendWithRetry(buildRequest(payload, modelId));

            // Defensive: a model that rejects thinkingConfig should still translate.
            if (thinking && response.statusCode() == 400
                    && response.body() != null
                    && response.body().toLowerCase(Locale.ROOT).contains("thinking")) {
                LOGGER.warning("Gemini rejected thinkingConfig for " + modelId + "; retrying without it");
                payload = buildPayload(command, maxOutputTokens, 0, false);
                response = sendWithRetry(buildRequest(payload, modelId));
            }

            int status = response.statusCode();
            String body = response.body() == null ? "" : response.body();
            // Quotas and overload are per model, so a 429/503 on one model does not mean every model is unusable.
            if (status == 429 || status == 503) {
                lastFailure = new TranslationException("Gemini API error (HTTP " + status + "): " + shortError(body));
                if (answered) {
                    // Another model already answered and its text was rejected by a quality guard. Rotating models
                    // again would only multiply latency and waste the daily quota, so fail immediately.
                    throw lastFailure;
                }
                LOGGER.warning("Gemini model '" + modelId + "' returned HTTP " + status
                        + "; trying the next candidate model");
                continue;
            }
            if (isModelUnavailable(status, body)) {
                lastFailure = new TranslationException("Gemini API error (HTTP " + status + "): "
                        + shortError(body));
                LOGGER.warning("Gemini model '" + modelId + "' is unavailable for this key (HTTP " + status
                        + "); trying the next candidate model");
                continue;
            }
            if (status < 200 || status >= 300) {
                throw new TranslationException("Gemini API error (HTTP " + status + "): " + shortError(body));
            }

            answered = true;
            TranslationResult result = parseResponse(body, modelId);
            if (!TranslationPrompt.isUsable(command.text(), result.translation())) {
                throw new TranslationException("Gemini returned unusable output: "
                        + TranslationPrompt.qualityProblem(command.text(), result.translation()));
            }
            activeModel.set(modelId);
            return result;
        }
        throw lastFailure == null
                ? new TranslationException("Gemini returned no usable model")
                : lastFailure;
    }

    /**
     * The models to try, in order: the model that already worked (or the configured one), then the remaining
     * candidates. Exposed for tests.
     */
    List<String> modelCandidates() {
        String configured = stripModelsPrefix(model);
        String active = activeModel.get();
        List<String> ordered = new ArrayList<>();
        ordered.add(active != null ? active : configured);
        if (!ordered.contains(configured)) {
            ordered.add(configured);
        }
        for (String fallback : FALLBACK_MODELS) {
            if (!ordered.contains(fallback)) {
                ordered.add(fallback);
            }
        }
        return ordered;
    }

    /** True when the status/body mean "this model id does not exist or is retired", not "your key is invalid". */
    static boolean isModelUnavailable(int status, String body) {
        if (status == 404) {
            return true;
        }
        if (status != 400 || body == null) {
            return false;
        }
        String text = body.toLowerCase(Locale.ROOT);
        return text.contains("no longer available")
                || text.contains("is not found")
                || text.contains("not supported for generatecontent")
                || text.contains("unknown name \"model\"");
    }

    private TranslationResult parseResponse(String body, String modelId) throws TranslationException {
        try {
            JsonNode root = Json.mapper().readTree(body);
            JsonNode candidates = root.path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) {
                String blockReason = root.path("promptFeedback").path("blockReason").asText("");
                throw new TranslationException("Gemini returned no translation"
                        + (blockReason.isBlank() ? "" : " (blocked: " + blockReason + ")"));
            }

            JsonNode first = candidates.get(0);
            String finishReason = first.path("finishReason").asText("");
            List<String> parts = new ArrayList<>();
            for (JsonNode part : first.path("content").path("parts")) {
                if (part.hasNonNull("text") && !part.path("thought").asBoolean(false)) {
                    parts.add(part.get("text").asText());
                }
            }
            String text = TranslationPrompt.cleanOutput(String.join("", parts));

            if ("MAX_TOKENS".equals(finishReason)) {
                throw new TranslationException("Gemini output was truncated (finishReason=MAX_TOKENS); "
                        + "raise DARIJA_LLM_MAX_TOKENS or lower GEMINI_THINKING_BUDGET");
            }
            if (BLOCKING_FINISH_REASONS.contains(finishReason)) {
                throw new TranslationException("Gemini blocked the translation (finishReason=" + finishReason + ")");
            }
            if (text.isBlank()) {
                throw new TranslationException("Gemini returned an empty translation"
                        + (finishReason.isBlank() ? "" : " (finishReason=" + finishReason + ")"));
            }
            return new TranslationResult(text, providerName(), modelId, null, false);
        } catch (TranslationException e) {
            throw e;
        } catch (Exception e) {
            throw new TranslationException("Unable to parse the Gemini response", e);
        }
    }

    private HttpRequest buildRequest(ObjectNode payload, String modelId) throws TranslationException {
        String url = endpoint + "/models/" + modelId + ":generateContent";
        try {
            return HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Accept", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(
                            Json.mapper().writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();
        } catch (Exception e) {
            throw new TranslationException("Unable to build the Gemini request", e);
        }
    }

    /**
     * Builds the generateContent body. Package-private so the request shape (prompt, thinking budget, safety
     * settings, token budget) is covered by deterministic tests.
     */
    static ObjectNode buildPayload(TranslationCommand command, int maxOutputTokens, int thinkingBudget,
                                   boolean includeThinking) {
        ObjectNode payload = Json.mapper().createObjectNode();
        payload.putObject("systemInstruction")
                .putArray("parts")
                .addObject()
                .put("text", TranslationPrompt.SYSTEM);

        ObjectNode userContent = payload.putArray("contents").addObject();
        userContent.put("role", "user");
        userContent.putArray("parts").addObject().put("text", TranslationPrompt.userPrompt(command));

        ObjectNode generationConfig = payload.putObject("generationConfig");
        generationConfig.put("temperature", 0.3);
        generationConfig.put("topP", 0.95);
        generationConfig.put("topK", 40);
        generationConfig.put("maxOutputTokens", maxOutputTokens);
        generationConfig.put("candidateCount", 1);
        if (includeThinking && thinkingBudget > 0) {
            generationConfig.putObject("thinkingConfig")
                    .put("thinkingBudget", thinkingBudget)
                    .put("includeThoughts", false);
        }

        var safety = payload.putArray("safetySettings");
        for (String category : List.of("HARM_CATEGORY_HARASSMENT", "HARM_CATEGORY_HATE_SPEECH",
                "HARM_CATEGORY_SEXUALLY_EXPLICIT", "HARM_CATEGORY_DANGEROUS_CONTENT")) {
            safety.addObject().put("category", category).put("threshold", "BLOCK_ONLY_HIGH");
        }
        return payload;
    }

    private HttpResponse<String> sendWithRetry(HttpRequest request) throws TranslationException {
        TranslationException last = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(
                        request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                // 429/503 mean "this model is rate-limited or overloaded right now". Retrying the same model wastes the
                // user's latency budget; the caller switches to the next candidate model instead.
                if (status == 429 || status == 503) {
                    return response;
                }
                if (status >= 500) {
                    last = new TranslationException("Gemini API error (HTTP " + status + "): "
                            + shortError(response.body()));
                    if (attempt < maxAttempts) {
                        long delay = retryDelayMillis(response, attempt);
                        LOGGER.log(Level.INFO, "Gemini HTTP " + status + " on attempt " + attempt
                                + ", retrying in " + delay + " ms");
                        sleep(delay);
                        continue;
                    }
                }
                return response;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new TranslationException("Gemini request interrupted", e);
            } catch (Exception e) {
                last = new TranslationException("Gemini request failed: " + e.getMessage(), e);
                if (attempt < maxAttempts) {
                    sleep(Math.min(8_000L, 600L * (1L << (attempt - 1))));
                }
            }
        }
        throw last == null ? new TranslationException("Gemini request failed") : last;
    }

    /**
     * Reads the server-provided retry delay (Retry-After header or Gemini retryDelay detail) and falls back to
     * exponential backoff. Capped at 10 seconds so a request cannot hang far beyond the configured timeout.
     */
    static long retryDelayMillis(HttpResponse<String> response, int attempt) {
        long delay = -1;
        String retryAfter = response.headers().firstValue("Retry-After").orElse("");
        if (!retryAfter.isBlank()) {
            try {
                delay = (long) (Double.parseDouble(retryAfter.trim()) * 1000);
            } catch (NumberFormatException ignored) {
                // HTTP-date format is not used by Gemini; keep the exponential fallback.
            }
        }
        if (delay < 0 && response.body() != null) {
            try {
                JsonNode details = Json.mapper().readTree(response.body()).path("error").path("details");
                for (JsonNode detail : details) {
                    String retryDelay = detail.path("retryDelay").asText("");
                    if (!retryDelay.isBlank()) {
                        delay = parseDurationMillis(retryDelay);
                        break;
                    }
                }
            } catch (Exception ignored) {
                // Not JSON or no retryDelay; use exponential backoff.
            }
        }
        if (delay < 0) {
            delay = Math.min(8_000L, 700L * (1L << (attempt - 1)));
        }
        return Math.max(0, Math.min(10_000L, delay));
    }

    private static long parseDurationMillis(String value) {
        String text = value.trim().toLowerCase(Locale.ROOT);
        try {
            if (text.endsWith("ms")) {
                return (long) Double.parseDouble(text.substring(0, text.length() - 2));
            }
            if (text.endsWith("s")) {
                return (long) (Double.parseDouble(text.substring(0, text.length() - 1)) * 1000);
            }
            return (long) (Double.parseDouble(text) * 1000);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean supportsThinking(String modelId) {
        String id = modelId.toLowerCase(Locale.ROOT);
        return (id.startsWith("gemini-2.5") || id.startsWith("gemini-3")) && !id.contains("lite");
    }

    private static String stripModelsPrefix(String value) {
        return value.startsWith("models/") ? value.substring("models/".length()) : value;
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
        return "gemini";
    }

    @Override
    public String modelName() {
        String active = activeModel.get();
        return active != null ? active : stripModelsPrefix(model);
    }

    @Override
    public boolean isAvailable() {
        return apiKey != null && !apiKey.isBlank() && model != null && !model.isBlank();
    }
}
