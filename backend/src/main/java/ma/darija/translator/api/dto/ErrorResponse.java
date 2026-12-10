package ma.darija.translator.api.dto;

public record ErrorResponse(
        String timestamp,
        int status,
        String error,
        String code,
        String message,
        String path,
        String requestId
) {
}
