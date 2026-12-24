package com.reference.rest.integration;

import com.reference.rest.infrastructure.security.DemoAccountGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every test runs in a transaction that is rolled back: the other tests log in with the demo accounts. */
class DemoAccountGuardIntegrationTest extends BaseIntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired PlatformTransactionManager transactions;

    private void start(String profile, String... variables) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profile);
        for (String v : variables) env.setProperty(v.split("=")[0], v.split("=")[1]);
        new DemoAccountGuard(jdbc, encoder, env, transactions).afterSingletonsInstantiated();
    }

    private void rolledBack(Runnable test) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            tx.setRollbackOnly();
            resetDemoPasswords();
            test.run();
        });
    }

    private void resetDemoPasswords() {
        jdbc.update("UPDATE users SET password_hash = ?, is_active = true WHERE username = 'admin'", encoder.encode("Admin@123!"));
        jdbc.update("UPDATE users SET password_hash = ?, is_active = true WHERE username = 'alice'", encoder.encode("Alice@123!"));
        jdbc.update("UPDATE users SET password_hash = ?, is_active = true WHERE username = 'bob'", encoder.encode("Bob@123!"));
    }

    private boolean hasPassword(String username, String password) {
        return encoder.matches(password, jdbc.queryForObject("SELECT password_hash FROM users WHERE username = ?", String.class, username));
    }

    private boolean active(String username) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT is_active FROM users WHERE username = ?", Boolean.class, username));
    }

    @Test
    void production_refuses_to_start_without_an_own_admin_password() {
        rolledBack(() -> assertThatThrownBy(() -> start("prod"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD"));
        rolledBack(() -> assertThatThrownBy(() -> start("prod", "ADMIN_PASSWORD=CHANGE_ME")).isInstanceOf(IllegalStateException.class));
        rolledBack(() -> assertThatThrownBy(() -> start("prod", "ADMIN_PASSWORD=Admin@123!")).isInstanceOf(IllegalStateException.class));
    }

    @Test
    void production_applies_own_passwords_and_deactivates_the_other_demo_accounts() {
        rolledBack(() -> {
            start("prod", "ADMIN_PASSWORD=own-admin-pw", "ALICE_PASSWORD=own-alice-pw");
            assertThat(hasPassword("admin", "own-admin-pw")).isTrue();
            assertThat(hasPassword("alice", "own-alice-pw")).isTrue();
            assertThat(active("admin")).isTrue();
            assertThat(active("alice")).isTrue();
            assertThat(active("bob")).isFalse();
        });
    }

    @Test
    void a_password_changed_later_is_kept_on_restart() {
        rolledBack(() -> {
            start("prod", "ADMIN_PASSWORD=first-pw");
            jdbc.update("UPDATE users SET password_hash = ? WHERE username = 'admin'", encoder.encode("changed-in-the-app"));
            start("prod", "ADMIN_PASSWORD=first-pw");
            start("prod");   // no longer needed once the demo password is gone
            assertThat(hasPassword("admin", "changed-in-the-app")).isTrue();
        });
    }

    @Test
    void development_keeps_the_demo_accounts() {
        rolledBack(() -> {
            start("dev");
            assertThat(hasPassword("admin", "Admin@123!")).isTrue();
            assertThat(active("bob")).isTrue();
        });
    }
}
