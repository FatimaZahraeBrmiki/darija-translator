package ma.darija.translator;

import ma.darija.translator.config.AppConfig;

/**
 * Deterministic configurations used by tests (no environment variables involved).
 */
public final class TestConfigs {

    private TestConfigs() {
    }

    public static AppConfig appConfig(String provider, boolean fallbackToOffline) {
        return new AppConfig(
                "127.0.0.1",
                0,
                "test:secret:user",
                400,
                32,
                0,
                "*",
                provider,
                "",
                "gemini-2.5-flash",
                "https://generativelanguage.googleapis.com/v1beta",
                0,
                1024,
                2,
                "https://api.example.test/v1",
                "",
                "test-model",
                15,
                fallbackToOffline,
                "test"
        );
    }
}
