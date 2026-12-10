package ma.darija.translator.service;

import ma.darija.translator.config.AppConfig;

public final class TranslationServiceFactory {

    private TranslationServiceFactory() {
    }

    public static TranslationService createPrimary(AppConfig config) {
        return switch (config.provider()) {
            case "gemini" -> new GeminiTranslationService(config);
            case "openai" -> new OpenAiCompatibleTranslationService(config);
            case "offline" -> new OfflineTranslationService();
            default -> throw new IllegalArgumentException("Unsupported provider: " + config.provider());
        };
    }
}
