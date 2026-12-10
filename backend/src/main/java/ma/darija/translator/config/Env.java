package ma.darija.translator.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Small environment reader supporting both process environment variables, system properties and an optional
 * {@code .env} file. Precedence: system property &gt; environment variable &gt; .env file &gt; default.
 */
final class Env {

    private final Map<String, String> environment = new HashMap<>();

    private Env() {
    }

    static Env load() {
        Env env = new Env();
        env.environment.putAll(System.getenv());
        Path dotenv = locateDotEnv();
        if (dotenv != null) {
            env.loadDotEnv(dotenv);
        }
        return env;
    }

    private static Path locateDotEnv() {
        Path current = Path.of(".env");
        if (Files.isRegularFile(current)) {
            return current;
        }
        Path backend = Path.of("backend", ".env");
        if (Files.isRegularFile(backend)) {
            return backend;
        }
        return null;
    }

    private void loadDotEnv(Path path) {
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("export ")) {
                    line = line.substring("export ".length()).trim();
                }
                int equals = line.indexOf('=');
                if (equals <= 0) {
                    continue;
                }
                String key = line.substring(0, equals).trim();
                String value = line.substring(equals + 1).trim();
                if (value.length() >= 2) {
                    char first = value.charAt(0);
                    char last = value.charAt(value.length() - 1);
                    if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                        value = value.substring(1, value.length() - 1);
                    }
                }
                environment.putIfAbsent(key, value);
            }
        } catch (IOException e) {
            System.err.println("[config] Unable to read " + path.toAbsolutePath() + ": " + e.getMessage());
        }
    }

    String get(String envKey, String propertyKey, String defaultValue) {
        String property = System.getProperty(propertyKey);
        if (property != null && !property.isBlank()) {
            return property;
        }
        String value = environment.get(envKey);
        if (value != null && !value.isBlank()) {
            return value;
        }
        return defaultValue;
    }

    int getInt(String envKey, String propertyKey, int defaultValue) {
        String value = get(envKey, propertyKey, null);
        if (value == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer for " + envKey + ": " + value, e);
        }
    }

    boolean getBoolean(String envKey, String propertyKey, boolean defaultValue) {
        String value = get(envKey, propertyKey, null);
        if (value == null) {
            return defaultValue;
        }
        return switch (value.trim().toLowerCase()) {
            case "1", "true", "yes", "on" -> true;
            case "0", "false", "no", "off" -> false;
            default -> throw new IllegalArgumentException("Invalid boolean for " + envKey + ": " + value);
        };
    }
}
