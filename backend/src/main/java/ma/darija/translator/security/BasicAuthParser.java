package ma.darija.translator.security;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Parser for the RFC 7617 HTTP Basic {@code Authorization} header.
 */
public final class BasicAuthParser {

    private BasicAuthParser() {
    }

    public record Credentials(String username, String password) {
    }

    /**
     * @return parsed credentials or {@code null} when the header is missing, malformed or does not use the Basic scheme.
     */
    public static Credentials parse(String authorizationHeader) {
        if (authorizationHeader == null) {
            return null;
        }
        String header = authorizationHeader.trim();
        if (header.length() < 6 || !header.regionMatches(true, 0, "Basic ", 0, 6)) {
            return null;
        }
        String encoded = header.substring(6).trim();
        if (encoded.isEmpty()) {
            return null;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(encoded);
            String value = new String(decoded, StandardCharsets.UTF_8);
            int separator = value.indexOf(':');
            if (separator <= 0) {
                return null;
            }
            return new Credentials(value.substring(0, separator), value.substring(separator + 1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
