package ma.darija.translator;

import ma.darija.translator.config.AppConfig;
import ma.darija.translator.http.CorsPolicy;
import ma.darija.translator.http.RateLimiter;
import ma.darija.translator.security.CredentialStore;
import ma.darija.translator.service.OfflineTranslationService;
import ma.darija.translator.service.TranslationCache;
import ma.darija.translator.service.TranslationOrchestrator;
import ma.darija.translator.service.TranslationService;
import ma.darija.translator.service.TranslationServiceFactory;

/**
 * Wires the application's singletons. One instance is created at startup and shared by Jersey, JASPIC and servlets.
 */
public final class AppServices {

    private final AppConfig config;
    private final CredentialStore credentials;
    private final CorsPolicy corsPolicy;
    private final TranslationCache cache;
    private final TranslationService primary;
    private final TranslationService offline;
    private final TranslationOrchestrator orchestrator;
    private final RateLimiter rateLimiter;

    public AppServices(AppConfig config) {
        this.config = config;
        this.credentials = CredentialStore.fromSpec(config.usersSpec());
        this.corsPolicy = CorsPolicy.fromConfig(config);
        this.cache = new TranslationCache(config.cacheSize());
        this.primary = TranslationServiceFactory.createPrimary(config);
        this.offline = new OfflineTranslationService();
        this.orchestrator = new TranslationOrchestrator(primary, offline, cache, config);
        this.rateLimiter = new RateLimiter(config.rateLimitPerMinute());
    }

    public AppConfig config() {
        return config;
    }

    public CredentialStore credentials() {
        return credentials;
    }

    public CorsPolicy corsPolicy() {
        return corsPolicy;
    }

    public TranslationCache cache() {
        return cache;
    }

    public TranslationService primaryService() {
        return primary;
    }

    public TranslationService offlineService() {
        return offline;
    }

    public TranslationOrchestrator orchestrator() {
        return orchestrator;
    }

    public RateLimiter rateLimiter() {
        return rateLimiter;
    }

    public boolean fallbackEnabled() {
        return config.fallbackToOffline() && !"offline".equals(config.provider());
    }

    public String providerSummary() {
        return primary.providerName() + " / " + primary.modelName();
    }
}
