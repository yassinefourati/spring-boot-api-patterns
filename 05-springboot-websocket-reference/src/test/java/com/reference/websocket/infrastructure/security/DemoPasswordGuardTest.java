package com.reference.websocket.infrastructure.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DemoPasswordGuardTest {

    private static void check(String password, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        DemoPasswordGuard.check(new SecurityUsersProperties(List.of(
            new SecurityUsersProperties.UserAccount("admin", password, List.of("ADMIN")))), env);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Admin@123!", "Bob@123!", "CHANGE_ME", ""})
    void production_refuses_public_and_empty_passwords(String password) {
        assertThatThrownBy(() -> check(password, "prod"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD");
    }

    @Test
    void production_accepts_an_own_password_and_development_the_default() {
        assertThatCode(() -> check("an-own-password", "prod")).doesNotThrowAnyException();
        assertThatCode(() -> check("Admin@123!")).doesNotThrowAnyException();
    }

    /** Changing a default in application.yml without the guard would silently disable the check. */
    @Test
    void guarded_passwords_are_the_defaults_in_application_yml() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/main/resources/application.yml"));
        Properties p = yaml.getObject();
        for (int i = 0; p.getProperty("app.security.users[" + i + "].username") != null; i++) {
            String user = p.getProperty("app.security.users[" + i + "].username");
            assertThat(p.getProperty("app.security.users[" + i + "].password"))
                .isEqualTo("${" + user.toUpperCase() + "_PASSWORD:" + DemoPasswordGuard.DEMO_PASSWORDS.get(user) + "}");
        }
    }
}
