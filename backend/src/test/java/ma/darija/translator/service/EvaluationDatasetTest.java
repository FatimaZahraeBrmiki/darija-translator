package ma.darija.translator.service;

import com.fasterxml.jackson.databind.JsonNode;
import ma.darija.translator.util.Json;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the quality of the human-curated evaluation set and proves that the offline phrasebook really reproduces the
 * entries it claims to cover. It is deterministic: no network, no API key, no model.
 */
class EvaluationDatasetTest {

    private static final Path DATASET = Path.of("src/test/resources/evaluation/darija-evaluation-set.json");
    private static final Set<String> REQUIRED_CATEGORIES = Set.of(
            "common_word", "simple_sentence", "expression", "idiom", "phrasal_verb", "informal", "slang",
            "figurative", "question", "emotional", "sarcasm", "ambiguous", "conversation", "paragraph");
    private static final Set<String> MEANING_REQUIRED = Set.of(
            "idiom", "figurative", "sarcasm", "ambiguous", "phrasal_verb");
    private static JsonNode dataset;

    @BeforeAll
    static void load() throws Exception {
        assertTrue(Files.exists(DATASET), "missing " + DATASET.toAbsolutePath());
        dataset = Json.mapper().readTree(Files.readString(DATASET));
    }

    @Test
    void containsAtLeastOneHundredItems() {
        assertTrue(dataset.path("entries").size() >= 100, "size=" + dataset.path("entries").size());
    }

    @Test
    void idsAreUniqueAndCategoriesCoverTheSpec() {
        Set<String> ids = new HashSet<>();
        Set<String> categories = new HashSet<>();
        for (JsonNode entry : dataset.path("entries")) {
            assertTrue(ids.add(entry.path("id").asText()), "duplicate id " + entry.path("id").asText());
            categories.add(entry.path("category").asText());
        }
        assertTrue(categories.containsAll(REQUIRED_CATEGORIES),
                "missing categories: " + difference(REQUIRED_CATEGORIES, categories));
    }

    @Test
    void everyEntryHasAnEnglishSourceAndArabicReference() {
        for (JsonNode entry : dataset.path("entries")) {
            String id = entry.path("id").asText();
            assertFalse(entry.path("english").asText().isBlank(), id + " has no English source");
            JsonNode references = entry.path("darija");
            assertTrue(references.isArray() && !references.isEmpty(), id + " has no Darija reference");
            String canonical = references.get(0).asText();
            assertFalse(canonical.isBlank(), id + " has a blank Darija reference");
            double arabic = arabicRatio(canonical);
            assertTrue(arabic >= 0.6, id + " reference is not mainly Arabic script (" + arabic + "): " + canonical);
        }
    }

    @Test
    void pragmaticCategoriesExplainTheirMeaning() {
        for (JsonNode entry : dataset.path("entries")) {
            String category = entry.path("category").asText();
            if (MEANING_REQUIRED.contains(category)) {
                assertFalse(entry.path("meaning").asText().isBlank(),
                        entry.path("id").asText() + " (" + category + ") needs a meaning explanation");
            }
        }
    }

    @Test
    void keyConceptsAreArabicAndPresentInTheReference() {
        for (JsonNode entry : dataset.path("entries")) {
            JsonNode concepts = entry.path("keyConcepts");
            assertTrue(concepts.isArray() && !concepts.isEmpty(), entry.path("id").asText() + " has no keyConcepts");
            String reference = TranslationPrompt.comparisonKey(entry.path("darija").get(0).asText());
            for (JsonNode concept : concepts) {
                String value = concept.asText();
                assertTrue(arabicRatio(value) >= 0.6, entry.path("id").asText() + " concept is not Arabic: " + value);
                assertTrue(reference.contains(TranslationPrompt.comparisonKey(value)),
                        entry.path("id").asText() + " concept missing from reference: " + value);
            }
        }
    }

    @Test
    void offlineEntriesAreReproducedExactlyByThePhrasebook() throws Exception {
        OfflineTranslationService service = new OfflineTranslationService();
        List<String> failures = new ArrayList<>();
        int checked = 0;
        for (JsonNode entry : dataset.path("entries")) {
            if (!entry.path("offline").asBoolean(false)) {
                continue;
            }
            checked++;
            String expected = entry.path("darija").get(0).asText();
            String actual = service.translate(
                    new TranslationCommand(entry.path("english").asText(), "auto", "ary")).translation();
            if (!TranslationPrompt.comparisonKey(expected).equals(TranslationPrompt.comparisonKey(actual))) {
                failures.add(entry.path("id").asText() + ": expected <" + expected + "> but was <" + actual + ">");
            }
        }
        assertTrue(checked >= 50, "only " + checked + " offline entries");
        assertEquals(List.of(), failures, "offline phrasebook mismatches:\n" + String.join("\n", failures));
    }

    private static double arabicRatio(String value) {
        int arabic = 0;
        int letters = 0;
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            if (Character.isLetter(codePoint)) {
                letters++;
                if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.ARABIC) {
                    arabic++;
                }
            }
            i += Character.charCount(codePoint);
        }
        return letters == 0 ? 0 : (double) arabic / letters;
    }

    private static Set<String> difference(Set<String> expected, Set<String> actual) {
        Set<String> missing = new HashSet<>(expected);
        missing.removeAll(actual);
        return missing;
    }
}
