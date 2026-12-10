package ma.darija.translator.service;

import ma.darija.translator.TestConfigs;
import ma.darija.translator.api.dto.TranslationRequest;
import ma.darija.translator.api.dto.TranslationResponse;
import ma.darija.translator.api.error.ApiException;
import ma.darija.translator.config.AppConfig;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationOrchestratorTest {

    private static final class StubService implements TranslationService {
        private final String provider;
        private final String model;
        private final boolean fail;
        private final String translation;
        private final AtomicInteger calls = new AtomicInteger();

        private StubService(String provider, boolean fail) {
            this(provider, "stub-v1", fail, "ترجمة");
        }

        private StubService(String provider, String model, boolean fail, String translation) {
            this.provider = provider;
            this.model = model;
            this.fail = fail;
            this.translation = translation;
        }

        @Override
        public TranslationResult translate(TranslationCommand command) throws TranslationException {
            calls.incrementAndGet();
            if (fail) {
                throw new TranslationException("provider down");
            }
            return new TranslationResult(translation, provider, model, null, false);
        }

        @Override
        public String providerName() {
            return provider;
        }

        @Override
        public String modelName() {
            return model;
        }

        @Override
        public boolean isAvailable() {
            return true;
        }
    }

    private static TranslationOrchestrator orchestrator(TranslationService primary, AppConfig config) {
        return new TranslationOrchestrator(primary, new OfflineTranslationService(), new TranslationCache(10), config);
    }

    @Test
    void usesThePrimaryProvider() {
        StubService primary = new StubService("primary", false);
        TranslationResponse response = orchestrator(primary, TestConfigs.appConfig("openai", true))
                .translate(new TranslationRequest("Hello", "English"));
        assertEquals("primary", response.provider());
        assertFalse(response.fallback());
        assertEquals(1, primary.calls.get());
    }

    @Test
    void fallsBackToTheOfflineDictionaryWhenTheLlmFails() {
        StubService primary = new StubService("primary", true);
        TranslationResponse response = orchestrator(primary, TestConfigs.appConfig("openai", true))
                .translate(new TranslationRequest("Hello", "auto"));
        assertEquals("offline-fallback", response.provider());
        assertTrue(response.fallback());
        assertTrue(response.translation().contains("السلام"));
        assertTrue(response.notice().contains("not equivalent to LLM translation quality"));
    }

    @Test
    void treatsEchoedEnglishAsAProviderFailure() {
        StubService primary = new StubService("primary", "stub-v1", false, "Hello");
        TranslationResponse response = orchestrator(primary, TestConfigs.appConfig("openai", true))
                .translate(new TranslationRequest("Hello", "auto"));
        assertEquals("offline-fallback", response.provider());
        assertTrue(response.fallback());
    }

    @Test
    void treatsOutputWithoutArabicScriptAsAProviderFailure() {
        StubService primary = new StubService("primary", "stub-v1", false, "Salam alikoum");
        TranslationResponse response = orchestrator(primary, TestConfigs.appConfig("openai", true))
                .translate(new TranslationRequest("Good morning", "auto"));
        assertEquals("offline-fallback", response.provider());
    }

    @Test
    void surfacesProviderFailuresWhenFallbackIsDisabled() {
        AppConfig config = TestConfigs.appConfig("openai", false);
        StubService primary = new StubService("primary", true);
        ApiException exception = assertThrows(ApiException.class,
                () -> orchestrator(primary, config).translate(new TranslationRequest("Hello", "auto")));
        assertEquals(502, exception.status());
        assertEquals("TRANSLATION_FAILED", exception.code());
    }

    @Test
    void validatesInput() {
        TranslationOrchestrator orchestrator = orchestrator(new StubService("primary", false),
                TestConfigs.appConfig("offline", true));

        ApiException blank = assertThrows(ApiException.class,
                () -> orchestrator.translate(new TranslationRequest("   ", "auto")));
        assertEquals("EMPTY_TEXT", blank.code());

        ApiException tooLong = assertThrows(ApiException.class,
                () -> orchestrator.translate(new TranslationRequest("x".repeat(401), "auto")));
        assertEquals("TEXT_TOO_LONG", tooLong.code());

        ApiException badLanguage = assertThrows(ApiException.class,
                () -> orchestrator.translate(new TranslationRequest("Hello", "<script>")));
        assertEquals("INVALID_SOURCE_LANGUAGE", badLanguage.code());
    }

    @Test
    void cachesRepeatedTranslations() {
        StubService primary = new StubService("primary", false);
        TranslationOrchestrator orchestrator = orchestrator(primary, TestConfigs.appConfig("offline", true));
        TranslationResponse first = orchestrator.translate(new TranslationRequest("Hello", "auto"));
        TranslationResponse second = orchestrator.translate(new TranslationRequest("Hello", "auto"));
        assertFalse(first.cached());
        assertTrue(second.cached());
        assertEquals(1, primary.calls.get());
    }

    @Test
    void cacheKeyIncludesProviderAndModel() {
        TranslationCache cache = new TranslationCache(10);
        AppConfig config = TestConfigs.appConfig("openai", true);
        StubService first = new StubService("primary", "model-a", false, "مرحبا بيك");
        StubService second = new StubService("primary", "model-b", false, "أهلا بيك");
        TranslationOrchestrator one = new TranslationOrchestrator(first, new OfflineTranslationService(), cache, config);
        TranslationOrchestrator two = new TranslationOrchestrator(second, new OfflineTranslationService(), cache, config);
        one.translate(new TranslationRequest("Hello", "auto"));
        TranslationResponse response = two.translate(new TranslationRequest("Hello", "auto"));
        assertFalse(response.cached());
        assertEquals("أهلا بيك", response.translation());
        assertEquals(1, second.calls.get());
    }

    @Test
    void doesNotCacheFallbackAnswers() {
        TranslationCache cache = new TranslationCache(10);
        AppConfig config = TestConfigs.appConfig("openai", true);
        StubService failing = new StubService("primary", true);
        new TranslationOrchestrator(failing, new OfflineTranslationService(), cache, config)
                .translate(new TranslationRequest("Hello", "auto"));
        assertEquals(0, cache.size());
    }

    @Test
    void doesNotCacheUnchangedOfflineText() {
        TranslationCache cache = new TranslationCache(10);
        AppConfig config = TestConfigs.appConfig("offline", true);
        TranslationOrchestrator orchestrator = new TranslationOrchestrator(
                new OfflineTranslationService(), new OfflineTranslationService(), cache, config);
        TranslationResponse response = orchestrator.translate(
                new TranslationRequest("The quarterly synergy roadmap needs alignment.", "auto"));
        assertEquals(0, cache.size());
        assertEquals("The quarterly synergy roadmap needs alignment.", response.translation());
    }
}
