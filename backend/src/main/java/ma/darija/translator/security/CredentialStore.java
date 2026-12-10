package ma.darija.translator.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * In-memory credential store configured with {@code DARIJA_USERS}.
 *
 * <p>Format: {@code username:password:role1+role2,username2:password2:user}. Passwords are compared in constant time.
 * For production use, put the service behind TLS and replace this demo store with an identity provider / hashed
 * credential database.</p>
 */
public final class CredentialStore {

    private static final byte[] DUMMY_PASSWORD = "dummy-password-for-timing".getBytes(StandardCharsets.UTF_8);

    private final Map<String, StoredUser> users;

    private CredentialStore(Map<String, StoredUser> users) {
        this.users = Collections.unmodifiableMap(users);
    }

    public static CredentialStore fromSpec(String spec) {
        if (spec == null || spec.isBlank()) {
            throw new IllegalArgumentException("DARIJA_USERS must contain at least one user");
        }

        Map<String, StoredUser> parsed = new LinkedHashMap<>();
        for (String rawEntry : spec.split(",")) {
            String entry = rawEntry.trim();
            if (entry.isEmpty()) {
                continue;
            }
            String[] parts = entry.split(":", 3);
            if (parts.length < 2) {
                throw new IllegalArgumentException("Invalid DARIJA_USERS entry (expected username:password[:roles])");
            }
            String username = parts[0].trim();
            String password = parts[1];
            if (username.isEmpty() || password.isEmpty()) {
                throw new IllegalArgumentException("DARIJA_USERS entries must have a non-empty username and password");
            }

            Set<String> roles = new LinkedHashSet<>();
            if (parts.length == 3 && !parts[2].isBlank()) {
                for (String role : parts[2].split("\\+")) {
                    if (!role.isBlank()) {
                        roles.add(role.trim());
                    }
                }
            }
            if (roles.isEmpty()) {
                roles.add("user");
            }

            if (parsed.put(username, new StoredUser(new AuthUser(username, roles), password)) != null) {
                throw new IllegalArgumentException("Duplicate username in DARIJA_USERS: " + username);
            }
        }

        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("DARIJA_USERS must contain at least one user");
        }
        return new CredentialStore(parsed);
    }

    /**
     * @return the authenticated principal, or {@code null} when credentials are invalid.
     */
    public AuthUser authenticate(String username, String password) {
        if (username == null) {
            return null;
        }
        StoredUser stored = users.get(username);
        byte[] expected = stored == null ? DUMMY_PASSWORD : stored.password().getBytes(StandardCharsets.UTF_8);
        byte[] supplied = (password == null ? "" : password).getBytes(StandardCharsets.UTF_8);
        boolean matches = MessageDigest.isEqual(expected, supplied);
        return matches && stored != null ? stored.user() : null;
    }

    public int size() {
        return users.size();
    }

    public Set<String> usernames() {
        return users.keySet();
    }

    private record StoredUser(AuthUser user, String password) {
    }
}
