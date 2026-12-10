package ma.darija.translator.api.dto;

import java.util.List;

public record InfoResponse(
        String name,
        String version,
        String description,
        String provider,
        String model,
        String promptVersion,
        boolean fallbackAvailable,
        int maxTextLength,
        int rateLimitPerMinute,
        List<String> supportedSourceLanguages,
        String targetLanguage,
        String authentication,
        String authenticatedAs,
        String translateEndpoint,
        String timestamp
) {
}
