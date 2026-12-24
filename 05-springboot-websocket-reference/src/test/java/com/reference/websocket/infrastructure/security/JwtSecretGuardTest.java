package com.reference.websocket.infrastructure.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecretGuardTest {

    private static JwtService create(String secret, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return new JwtService(secret, 900_000L, "test", env);
    }

    @Test
    void production_refuses_the_public_default_key() {
        assertThatThrownBy(() -> create(JwtService.PUBLIC_DEV_SECRET, "prod"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
    }

    @Test
    void production_accepts_an_own_key_and_development_the_default() {
        assertThatCode(() -> create("an-own-key-with-at-least-32-characters", "prod")).doesNotThrowAnyException();
        assertThatCode(() -> create(JwtService.PUBLIC_DEV_SECRET)).doesNotThrowAnyException();
    }

    /** Changing the default in application.yml without the constant would silently disable the check. */
    @Test
    void guarded_key_is_the_default_in_application_yml() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/main/resources/application.yml"));
        assertThat(yaml.getObject().getProperty("app.jwt.secret")).isEqualTo("${JWT_SECRET:" + JwtService.PUBLIC_DEV_SECRET + "}");
    }
}
