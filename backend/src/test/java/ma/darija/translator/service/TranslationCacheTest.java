package ma.darija.translator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationCacheTest {

    private static TranslationResult result(String text) {
        return new TranslationResult(text, "test", "test", null, false);
    }

    @Test
    void storesAndRetrievesResults() {
        TranslationCache cache = new TranslationCache(2);
        cache.put("a", result("A"));
        assertTrue(cache.get("a").isPresent());
        assertEquals("A", cache.get("a").orElseThrow().translation());
    }

    @Test
    void evictsTheLeastRecentlyUsedEntry() {
        TranslationCache cache = new TranslationCache(2);
        cache.put("a", result("A"));
        cache.put("b", result("B"));
        cache.get("a"); // mark "a" as recently used
        cache.put("c", result("C"));
        assertTrue(cache.get("a").isPresent());
        assertFalse(cache.get("b").isPresent());
        assertTrue(cache.get("c").isPresent());
    }

    @Test
    void disabledCacheNeverStores() {
        TranslationCache cache = new TranslationCache(0);
        cache.put("a", result("A"));
        assertTrue(cache.get("a").isEmpty());
        assertEquals(0, cache.size());
    }
}
