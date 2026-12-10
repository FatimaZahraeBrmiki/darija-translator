package ma.darija.translator.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CredentialStoreTest {

    @Test
    void authenticatesConfiguredUsers() {
        CredentialStore store = CredentialStore.fromSpec("darija:darija123:user,admin:secret:user+admin");
        AuthUser user = store.authenticate("darija", "darija123");
        assertNotNull(user);
        assertEquals("darija", user.getName());
        assertTrue(user.roles().contains("user"));

        AuthUser admin = store.authenticate("admin", "secret");
        assertNotNull(admin);
        assertTrue(admin.roles().contains("admin"));
    }

    @Test
    void rejectsWrongCredentials() {
        CredentialStore store = CredentialStore.fromSpec("darija:darija123:user");
        assertNull(store.authenticate("darija", "wrong"));
        assertNull(store.authenticate("unknown", "darija123"));
        assertNull(store.authenticate(null, "darija123"));
        assertNull(store.authenticate("darija", null));
    }

    @Test
    void defaultsToUserRole() {
        CredentialStore store = CredentialStore.fromSpec("darija:darija123");
        assertTrue(store.authenticate("darija", "darija123").roles().contains("user"));
    }

    @Test
    void rejectsInvalidSpecs() {
        assertThrows(IllegalArgumentException.class, () -> CredentialStore.fromSpec(""));
        assertThrows(IllegalArgumentException.class, () -> CredentialStore.fromSpec("no-password"));
        assertThrows(IllegalArgumentException.class, () -> CredentialStore.fromSpec("only-name:"));
        assertThrows(IllegalArgumentException.class,
                () -> CredentialStore.fromSpec("a:1:user,a:2:user"));
    }
}
