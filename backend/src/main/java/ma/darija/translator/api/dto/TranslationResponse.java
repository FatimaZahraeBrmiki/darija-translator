package ma.darija.translator.api.dto;

public record TranslationResponse(
        String id,
        String sourceText,
        String translation,
        String sourceLanguage,
        String targetLanguage,
        String targetLanguageName,
        String provider,
        String model,
        boolean cached,
        boolean fallback,
        long latencyMs,
        String timestamp,
        String notice,
        boolean translated,
        String upstreamError
) {
}
