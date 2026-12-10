package ma.darija.translator.service;

import com.fasterxml.jackson.databind.JsonNode;
import ma.darija.translator.util.Json;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the mission dataset: 40 everyday sentences across the ten requested categories (conversation, questions,
 * requests, travel, shopping, restaurants, professional, complex, idioms, negatives, grammar). References are natural
 * Darija written by hand; the six reference sentences from the specification must appear verbatim.
 */
class MissionDatasetTest {

    private static final Path DATASET = Path.of("src/test/resources/evaluation/darija-mission-set.json");
    private static final Set<String> REQUIRED_CATEGORIES = Set.of(
            "conversation", "question", "request", "travel", "shopping", "restaurant",
            "professional", "complex", "idiom", "negative", "grammar");

    private static final List<String> SPEC_REFERENCES = List.of(
            "سلام، كيداير؟",
            "واش ممكن تعطيني كاس ديال الما، عافاك؟",
            "فين كاينة محطة القطار؟",
            "ما فهمتش شنو كتعني.",
            "شكراً بزاف آ صاحبي.",
            "بغيت نشري تذكرة لمراكش.");

    private static JsonNode dataset;

    @BeforeAll
    static void load() throws Exception {
        assertTrue(Files.exists(DATASET), "missing " + DATASET.toAbsolutePath());
        dataset = Json.mapper().readTree(Files.readString(DATASET));
    }

    @Test
    void hasAtLeastThirtyItemsAcrossEveryRequestedCategory() {
        assertTrue(dataset.path("entries").size() >= 30, "size=" + dataset.path("entries").size());
        Set<String> categories = new HashSet<>();
        for (JsonNode entry : dataset.path("entries")) {
            categories.add(entry.path("category").asText());
            assertTrue(REQUIRED_CATEGORIES.contains(entry.path("category").asText()),
                    "unexpected category " + entry.path("category").asText());
        }
        assertTrue(categories.containsAll(REQUIRED_CATEGORIES),
                "missing categories: " + REQUIRED_CATEGORIES.stream().filter(c -> !categories.contains(c)).toList());
    }

    @Test
    void everyItemIsWellFormed() {
        Set<String> ids = new HashSet<>();
        for (JsonNode entry : dataset.path("entries")) {
            String id = entry.path("id").asText();
            assertTrue(ids.add(id), "duplicate id " + id);
            assertFalse(entry.path("english").asText().isBlank(), id + " has no English source");
            assertFalse(entry.path("meaning").asText().isBlank(), id + " has no meaning explanation");
            assertTrue(entry.path("darija").isArray() && !entry.path("darija").isEmpty(), id + " has no Darija reference");
            assertTrue(entry.path("keyConcepts").isArray() && !entry.path("keyConcepts").isEmpty(),
                    id + " has no key concepts");
            String reference = entry.path("darija").get(0).asText();
            assertTrue(reference.codePoints().anyMatch(c -> c >= 0x0600 && c <= 0x06FF),
                    id + " reference is not Arabic script: " + reference);
            assertFalse(entry.path("offline").asBoolean(false),
                    id + " must not claim offline phrasebook coverage");
        }
    }

    @Test
    void containsTheSixReferenceSentencesFromTheSpecification() {
        Set<String> references = new HashSet<>();
        for (JsonNode entry : dataset.path("entries")) {
            entry.path("darija").forEach(node -> references.add(node.asText()));
        }
        for (String expected : SPEC_REFERENCES) {
            assertTrue(references.contains(expected), "missing specification reference: " + expected);
        }
    }

    @Test
    void englishSourcesAreUnique() {
        Set<String> english = new HashSet<>();
        for (JsonNode entry : dataset.path("entries")) {
            assertTrue(english.add(entry.path("english").asText().toLowerCase()),
                    "duplicate English source " + entry.path("english").asText());
        }
    }
}
