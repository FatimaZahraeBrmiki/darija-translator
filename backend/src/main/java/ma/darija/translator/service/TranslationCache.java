package ma.darija.translator.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Small thread-safe LRU cache for repeated translations.
 */
public final class TranslationCache {

    private final int maxSize;
    private final Map<String, TranslationResult> entries;

    public TranslationCache(int maxSize) {
        this.maxSize = maxSize;
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, TranslationResult> eldest) {
                return maxSize > 0 && size() > maxSize;
            }
        };
    }

    public synchronized Optional<TranslationResult> get(String key) {
        if (maxSize <= 0) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries.get(key));
    }

    public synchronized void put(String key, TranslationResult result) {
        if (maxSize > 0) {
            entries.put(key, result);
        }
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }
}
