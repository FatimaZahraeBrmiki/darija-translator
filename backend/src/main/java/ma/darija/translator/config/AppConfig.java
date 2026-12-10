package ma.darija.translator.config;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable application configuration, loaded from environment variables, system properties or a .env file.
 */
public record AppConfig(
        String host,
        int port,
        String usersSpec,
        int maxTextLength,
        int cacheSize,
        int rateLimitPerMinute,
        String corsOrigins,
        String provider,
        String geminiApiKey,
        String geminiModel,
        String geminiEndpoint,
        int geminiThinkingBudget,
        int llmMaxOutputTokens,
        int llmMaxAttempts,
        String openAiBaseUrl,
        String openAiApiKey,
        String openAiModel,
        int llmTimeoutSeconds,
        boolean fallbackToOffline,
        String version
) {

    public static final String DEFAULT_USERS = "darija:darija123:user";
    public static final Set<String> SUPPORTED_PROVIDERS = Set.of("gemini", "openai", "offline");

    public static AppConfig load() {
        Env env = Env.load();

        String geminiApiKey = env.get("GEMINI_API_KEY", "gemini.api.key", "");
        String geminiModel = env.get("GEMINI_MODEL", "gemini.model", "gemini-3.5-flash-lite");
        String geminiEndpoint = env.get("GEMINI_API_URL", "gemini.api.url",
                "https://generativelanguage.googleapis.com/v1beta");
        String openAiBaseUrl = env.get("OPENAI_BASE_URL", "openai.base.url", "");
        String openAiApiKey = env.get("OPENAI_API_KEY", "openai.api.key", "");
        String openAiModel = env.get("OPENAI_MODEL", "openai.model", "");

        String requestedProvider = env.get("TRANSLATOR_PROVIDER", "translator.provider", "auto")
                .trim()
                .toLowerCase(Locale.ROOT);
        String provider = resolveProvider(requestedProvider, geminiApiKey, openAiBaseUrl, openAiModel);

        int port = env.getInt("DARIJA_PORT", "darija.port", 8080);
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("DARIJA_PORT must be between 0 and 65535");
        }

        int maxTextLength = env.getInt("DARIJA_MAX_TEXT_LENGTH", "darija.maxTextLength", 5000);
        if (maxTextLength < 1 || maxTextLength > 20_000) {
            throw new IllegalArgumentException("DARIJA_MAX_TEXT_LENGTH must be between 1 and 20000");
        }

        int cacheSize = env.getInt("DARIJA_CACHE_SIZE", "darija.cacheSize", 500);
        if (cacheSize < 0 || cacheSize > 100_000) {
            throw new IllegalArgumentException("DARIJA_CACHE_SIZE must be between 0 and 100000");
        }

        int rateLimit = env.getInt("DARIJA_RATE_LIMIT", "darija.rateLimit", 60);
        if (rateLimit < 0 || rateLimit > 100_000) {
            throw new IllegalArgumentException("DARIJA_RATE_LIMIT must be between 0 and 100000");
        }

        int timeout = env.getInt("DARIJA_LLM_TIMEOUT_SECONDS", "darija.llmTimeoutSeconds", 45);
        if (timeout < 5 || timeout > 300) {
            throw new IllegalArgumentException("DARIJA_LLM_TIMEOUT_SECONDS must be between 5 and 300");
        }

        int thinkingBudget = env.getInt("GEMINI_THINKING_BUDGET", "gemini.thinkingBudget", 1024);
        if (thinkingBudget < -1 || thinkingBudget > 32_768) {
            throw new IllegalArgumentException("GEMINI_THINKING_BUDGET must be -1 (model default), 0 (disabled) "
                    + "or between 1 and 32768");
        }

        int maxOutputTokens = env.getInt("DARIJA_LLM_MAX_TOKENS", "darija.llmMaxTokens", 4096);
        if (maxOutputTokens < 256 || maxOutputTokens > 16_384) {
            throw new IllegalArgumentException("DARIJA_LLM_MAX_TOKENS must be between 256 and 16384");
        }

        int maxAttempts = env.getInt("DARIJA_LLM_MAX_ATTEMPTS", "darija.llmMaxAttempts", 3);
        if (maxAttempts < 1 || maxAttempts > 5) {
            throw new IllegalArgumentException("DARIJA_LLM_MAX_ATTEMPTS must be between 1 and 5");
        }

        return new AppConfig(
                env.get("DARIJA_HOST", "darija.host", "0.0.0.0").trim(),
                port,
                env.get("DARIJA_USERS", "darija.users", DEFAULT_USERS),
                maxTextLength,
                cacheSize,
                rateLimit,
                env.get("DARIJA_CORS_ORIGINS", "darija.corsOrigins", "*"),
                provider,
                geminiApiKey,
                geminiModel,
                geminiEndpoint,
                thinkingBudget,
                maxOutputTokens,
                maxAttempts,
                openAiBaseUrl,
                openAiApiKey,
                openAiModel,
                timeout,
                env.getBoolean("DARIJA_FALLBACK_TO_OFFLINE", "darija.fallbackToOffline", true),
                "1.0.0"
        );
    }

    private static String resolveProvider(String requested, String geminiApiKey, String openAiBaseUrl,
                                          String openAiModel) {
        if ("auto".equals(requested)) {
            if (geminiApiKey != null && !geminiApiKey.isBlank()) {
                return "gemini";
            }
            if (openAiBaseUrl != null && !openAiBaseUrl.isBlank() && openAiModel != null && !openAiModel.isBlank()) {
                return "openai";
            }
            return "offline";
        }
        if (!SUPPORTED_PROVIDERS.contains(requested)) {
            throw new IllegalArgumentException("TRANSLATOR_PROVIDER must be one of auto, gemini, openai, offline");
        }
        if ("gemini".equals(requested) && (geminiApiKey == null || geminiApiKey.isBlank())) {
            throw new IllegalArgumentException("TRANSLATOR_PROVIDER=gemini requires GEMINI_API_KEY");
        }
        if ("openai".equals(requested) && (openAiBaseUrl == null || openAiBaseUrl.isBlank())) {
            throw new IllegalArgumentException("TRANSLATOR_PROVIDER=openai requires OPENAI_BASE_URL, for example "
                    + "https://api.groq.com/openai/v1 or https://openrouter.ai/api/v1");
        }
        if ("openai".equals(requested) && (openAiModel == null || openAiModel.isBlank())) {
            throw new IllegalArgumentException("TRANSLATOR_PROVIDER=openai requires OPENAI_MODEL");
        }
        return requested;
    }

    public List<String> corsOriginList() {
        if (corsOrigins == null || corsOrigins.isBlank() || "*".equals(corsOrigins.trim())) {
            return List.of();
        }
        return Arrays.stream(corsOrigins.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }

    public boolean corsAllowAll() {
        return corsOrigins == null || corsOrigins.isBlank() || "*".equals(corsOrigins.trim());
    }

    public String describe() {
        return "provider=" + provider
                + ", geminiModel=" + geminiModel
                + ", openAiModel=" + openAiModel
                + ", thinkingBudget=" + geminiThinkingBudget
                + ", maxOutputTokens=" + llmMaxOutputTokens
                + ", host=" + host
                + ", port=" + port
                + ", rateLimit=" + rateLimitPerMinute + "/min"
                + ", cache=" + cacheSize
                + ", fallback=" + fallbackToOffline
                + ", cors=" + (corsAllowAll() ? "*" : corsOrigins);
    }
}
