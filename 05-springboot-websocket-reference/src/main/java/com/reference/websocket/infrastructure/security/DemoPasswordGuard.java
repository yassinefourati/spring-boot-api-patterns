package com.reference.websocket.infrastructure.security;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.util.Map;

/** With the "prod" profile, refuses to start with the demo passwords: they are public, admin included. */
final class DemoPasswordGuard {

    /** The defaults in application.yml. */
    static final Map<String, String> DEMO_PASSWORDS = Map.of(
        "admin", "Admin@123!", "alice", "Alice@123!", "bob", "Bob@123!");

    private DemoPasswordGuard() {}

    static void check(SecurityUsersProperties props, Environment environment) {
        if (!environment.acceptsProfiles(Profiles.of("prod"))) return;
        for (SecurityUsersProperties.UserAccount u : props.users()) {
            String p = u.password();
            if (p == null || p.isBlank() || p.equals("CHANGE_ME") || DEMO_PASSWORDS.containsValue(p)) {
                throw new IllegalStateException("The password of user '" + u.username() + "' is empty or a public default, which must not be "
                    + "used in production. Set " + u.username().toUpperCase() + "_PASSWORD, or remove the user from app.security.users");
            }
        }
    }
}
