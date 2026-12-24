package com.reference.rest.infrastructure.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Takes care of the accounts seeded by V5__seed_data.sql, whose passwords are public. Runs after Flyway and before
 * the web server accepts requests, and only touches accounts that still have their demo password:
 *
 * - ADMIN_PASSWORD, ALICE_PASSWORD, BOB_PASSWORD or MANAGER_PASSWORD set → becomes the account's password
 * - "prod" profile, ADMIN_PASSWORD not set                                → the application refuses to start
 * - "prod" profile, another password not set                              → that account is deactivated
 *
 * A password changed later through the API is never overwritten.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DemoAccountGuard implements SmartInitializingSingleton {

    static final Map<String, String> DEMO_PASSWORDS = Map.of("admin", "Admin@123!", "alice", "Alice@123!",
        "bob", "Bob@123!", "manager", "Manager@123!", "viewer", "Admin@123!");

    private record Account(UUID id, String username, String passwordHash) {}

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final Environment environment;
    private final PlatformTransactionManager transactionManager;

    @Override
    public void afterSingletonsInstantiated() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> secureDemoAccounts());
    }

    private void secureDemoAccounts() {
        boolean production = environment.acceptsProfiles(Profiles.of("prod"));
        List<Account> accounts = jdbc.query("SELECT id, username, password_hash FROM users WHERE username IN ('admin', 'alice', 'bob', 'manager', 'viewer')",
            (rs, i) -> new Account(rs.getObject("id", UUID.class), rs.getString("username"), rs.getString("password_hash")));
        for (Account account : accounts) {
            String variable = account.username().toUpperCase() + "_PASSWORD";
            String own = ownPassword(environment.getProperty(variable));
            if (own == null && !production) continue;
            if (!encoder.matches(DEMO_PASSWORDS.get(account.username()), account.passwordHash())) continue;

            if (own != null) {
                jdbc.update("UPDATE users SET password_hash = ?, version = version + 1, updated_at = now() WHERE id = ? AND password_hash = ?",
                    encoder.encode(own), account.id(), account.passwordHash());
                log.info("Demo password of '{}' replaced by {}", account.username(), variable);
            } else if (account.username().equals("admin")) {
                throw new IllegalStateException("ADMIN_PASSWORD is not set: user 'admin' still has the public demo password, "
                    + "which must not be used in production. Set ADMIN_PASSWORD to a password of your own");
            } else if (jdbc.update("UPDATE users SET is_active = false, version = version + 1, updated_at = now() WHERE id = ? AND is_active", account.id()) > 0) {
                log.warn("Demo account '{}' deactivated: it still had its public password. Set {} to use it", account.username(), variable);
            }
            jdbc.update("UPDATE refresh_tokens SET revoked = true WHERE user_id = ?", account.id());
        }
    }

    /** null when unset, empty, the placeholder of k8s/deployment.yml or one of the public passwords. */
    private static String ownPassword(String value) {
        return value == null || value.isBlank() || value.equals("CHANGE_ME") || DEMO_PASSWORDS.containsValue(value) ? null : value;
    }
}
