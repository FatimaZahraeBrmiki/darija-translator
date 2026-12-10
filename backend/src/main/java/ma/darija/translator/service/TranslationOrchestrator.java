package ma.darija.translator.service;

import ma.darija.translator.api.dto.TranslationRequest;
import ma.darija.translator.api.dto.TranslationResponse;
import ma.darija.translator.api.error.ApiException;
import ma.darija.translator.config.AppConfig;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Coordinates validation, caching, LLM invocation and the offline resilience fallback.
 *
 * <p>Quality rules enforced here:</p>
 * <ul>
 *   <li>a successful LLM translation is never replaced by the offline dictionary;</li>
 *   <li>provider output that is empty, echoed, transliterated, truncated or contains meta commentary is treated as a
 *       provider failure, so the offline fallback (or a 502 when fallback is disabled) is used instead;</li>
 *   <li>only successful, usable translations are cached; the cache key includes the provider, the model and the prompt
 *       version so a configuration or prompt change never serves a stale result;</li>
 *   <li>every offline answer is marked {@code fallback=true} (when it replaces a failed LLM) and carries a notice
 *       that the phrasebook is not equivalent to LLM translation.</li>
 * </ul>
 */
public final class TranslationOrchestrator {

    private static final Logger LOGGER = Logger.getLogger(TranslationOrchestrator.class.getName());
    private static final String TARGET_LANGUAGE = "ary";
    private static final String FALLBACK_NOTICE = "The LLM provider was unavailable, so the offline phrasebook "
            + "answered instead. That output is not equivalent to LLM translation quality.";

    private final TranslationService primary;
    private final TranslationService fallback;
    private final TranslationCache cache;
    private final AppConfig config;

    public TranslationOrchestrator(TranslationService primary, TranslationService fallback,
                                    TranslationCache cache, AppConfig config) {
        this.primary = primary;
        this.fallback = fallback;
        this.cache = cache;
        this.config = config;
    }

    public TranslationResponse translate(TranslationRequest request) {
        if (request == null) {
            throw ApiException.badRequest("EMPTY_BODY", "A JSON body with a non-empty 'text' field is required.");
        }
        String text = request.text() == null ? "" : request.text().strip();
        if (text.isEmpty()) {
            throw ApiException.badRequest("EMPTY_TEXT", "'text' must not be blank.");
        }
        int codePoints = text.codePointCount(0, text.length());
        if (codePoints > config.maxTextLength()) {
            throw ApiException.badRequest("TEXT_TOO_LONG",
                    "'text' must contain at most " + config.maxTextLength() + " characters (received " + codePoints + ").");
        }

        String sourceLanguage = normalizeSourceLanguage(request.sourceLanguage());
        TranslationCommand command = new TranslationCommand(text, sourceLanguage, TARGET_LANGUAGE);
        String cacheKey = TranslationPrompt.VERSION + "\u0000" + primary.providerName() + "\u0000"
                + primary.modelName() + "\u0000" + sourceLanguage.toLowerCase(Locale.ROOT) + "\u0000" + text;

        long started = System.nanoTime();
        var cached = cache.get(cacheKey);
        if (cached.isPresent()) {
            return response(cached.get(), text, sourceLanguage, 0, true);
        }

        TranslationResult result = null;
        String failureReason = null;
        try {
            TranslationResult candidate = primary.translate(command);
            // The offline phrasebook deliberately returns the source unchanged when it has no reliable entry and
            // explains that in its notice; that is honest output, not a provider failure.
            boolean deterministicProvider = "offline-demo".equals(primary.providerName());
            String problem = deterministicProvider ? null
                    : TranslationPrompt.qualityProblem(text, candidate.translation());
            if (problem == null) {
                result = candidate;
            } else {
                failureReason = "unusable provider output (" + problem + ")";
            }
        } catch (TranslationException primaryFailure) {
            failureReason = primaryFailure.getMessage();
        }

        boolean fallbackUsed = false;
        if (result == null) {
            LOGGER.log(Level.WARNING, "Primary translation provider failed: " + failureReason);
            if (!config.fallbackToOffline() || "offline".equals(config.provider())) {
                throw ApiException.badGateway("TRANSLATION_FAILED",
                        "The translation provider is unavailable. Please try again later.");
            }
            try {
                TranslationResult offline = fallback.translate(command);
                result = new TranslationResult(
                        offline.translation(),
                        "offline-fallback",
                        offline.model(),
                        joinNotice(FALLBACK_NOTICE, offline.notice()),
                        true
                );
                fallbackUsed = true;
            } catch (TranslationException fallbackFailure) {
                LOGGER.log(Level.SEVERE, "Offline fallback failed", fallbackFailure);
                throw ApiException.badGateway("TRANSLATION_FAILED",
                        "The translation provider is unavailable. Please try again later.");
            }
        }

        if (result.translation() == null || result.translation().isBlank()) {
            throw ApiException.badGateway("EMPTY_TRANSLATION", "The translation provider returned an empty result.");
        }

        long latencyMs = (System.nanoTime() - started) / 1_000_000L;
        // Never cache a fallback answer or an unchanged source: they are not translations and would hide recovery.
        if (!fallbackUsed && !TranslationPrompt.isUnchanged(text, result.translation())) {
            cache.put(cacheKey, result);
        }
        return response(result, text, sourceLanguage, latencyMs, false,
                fallbackUsed ? failureReason : null);
    }

    private static TranslationResponse response(TranslationResult result, String text, String sourceLanguage,
                                                long latencyMs, boolean cached) {
        return response(result, text, sourceLanguage, latencyMs, cached, null);
    }

    private static TranslationResponse response(TranslationResult result, String text, String sourceLanguage,
                                                long latencyMs, boolean cached, String upstreamError) {
        return new TranslationResponse(
                UUID.randomUUID().toString(),
                text,
                result.translation(),
                sourceLanguage,
                TARGET_LANGUAGE,
                "Moroccan Darija",
                result.provider(),
                result.model(),
                cached,
                result.fallback(),
                latencyMs,
                Instant.now().toString(),
                result.notice(),
                !TranslationPrompt.isUnchanged(text, result.translation()),
                upstreamError == null ? null : abbreviate(upstreamError)
        );
    }

    private static String abbreviate(String value) {
        String cleaned = value.replaceAll("\\s+", " ").trim();
        return cleaned.length() <= 240 ? cleaned : cleaned.substring(0, 240) + "...";
    }

    private static String normalizeSourceLanguage(String requested) {
        if (requested == null || requested.isBlank() || "auto".equalsIgnoreCase(requested.trim())) {
            return "auto";
        }
        String value = requested.trim();
        if (!value.matches("[A-Za-z][A-Za-z .-]{0,39}")) {
            throw ApiException.badRequest("INVALID_SOURCE_LANGUAGE",
                    "'sourceLanguage' must be a language name or code such as 'English', 'fr' or 'auto'.");
        }
        return value;
    }

    private static String joinNotice(String first, String second) {
        if (first == null || first.isBlank()) {
            return second;
        }
        if (second == null || second.isBlank()) {
            return first;
        }
        return first + " " + second;
    }

    public TranslationService primaryService() {
        return primary;
    }

    public TranslationService fallbackService() {
        return fallback;
    }
}
