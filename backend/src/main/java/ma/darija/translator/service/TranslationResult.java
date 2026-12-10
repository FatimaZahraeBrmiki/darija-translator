package ma.darija.translator.service;

public record TranslationResult(
        String translation,
        String provider,
        String model,
        String notice,
        boolean fallback
) {
}
