package ma.darija.translator.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BasicAuthParserTest {

    private static String header(String value) {
        return "Basic " + Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void parsesValidCredentials() {
        BasicAuthParser.Credentials credentials = BasicAuthParser.parse(header("darija:darija123"));
        assertEquals("darija", credentials.username());
        assertEquals("darija123", credentials.password());
    }

    @Test
    void keepsColonsInPassword() {
        BasicAuthParser.Credentials credentials = BasicAuthParser.parse(header("user:pass:with:colons"));
        assertEquals("user", credentials.username());
        assertEquals("pass:with:colons", credentials.password());
    }

    @Test
    void isCaseInsensitiveForTheScheme() {
        String encoded = Base64.getEncoder().encodeToString("user:pass".getBytes(StandardCharsets.UTF_8));
        assertEquals("user", BasicAuthParser.parse("basic " + encoded).username());
    }

    @Test
    void rejectsMissingOrMalformedHeaders() {
        assertNull(BasicAuthParser.parse(null));
        assertNull(BasicAuthParser.parse(""));
        assertNull(BasicAuthParser.parse("Bearer token"));
        assertNull(BasicAuthParser.parse("Basic"));
        assertNull(BasicAuthParser.parse("Basic !!!not-base64!!!"));
        assertNull(BasicAuthParser.parse(header("no-colon")));
    }

    @Test
    void supportsUtf8Credentials() {
        BasicAuthParser.Credentials credentials = BasicAuthParser.parse(header("مستخدم:كلمةالسر"));
        assertEquals("مستخدم", credentials.username());
        assertEquals("كلمةالسر", credentials.password());
    }
}
