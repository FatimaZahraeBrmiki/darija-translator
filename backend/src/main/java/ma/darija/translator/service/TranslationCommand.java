package ma.darija.translator.service;

public record TranslationCommand(String text, String sourceLanguage, String targetLanguage) {
}
