package ma.darija.translator.security;

import java.security.Principal;
import java.util.Set;

/**
 * Authenticated application principal with one or more roles.
 */
public record AuthUser(String username, Set<String> roles) implements Principal {

    public AuthUser {
        roles = Set.copyOf(roles);
    }

    @Override
    public String getName() {
        return username;
    }
}
