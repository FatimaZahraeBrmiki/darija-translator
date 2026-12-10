package ma.darija.translator.service;

/**
 * Provider abstraction: Google Gemini, an OpenAI-compatible local server, or the offline demo dictionary.
 */
public interface TranslationService {

    TranslationResult translate(TranslationCommand command) throws TranslationException;

    String providerName();

    String modelName();

    boolean isAvailable();
}
