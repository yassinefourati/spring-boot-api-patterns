package com.reference.rest.infrastructure.security.util;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecretGuardTest {

    private static JwtUtil create(String secret, String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return new JwtUtil(secret, 900_000L, 604_800_000L, env);
    }

    @Test
    void production_refuses_the_public_default_key() {
        assertThatThrownBy(() -> create(JwtUtil.PUBLIC_DEV_SECRET, "prod"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
    }

    @Test
    void production_accepts_an_own_key_and_development_the_default() {
        assertThatCode(() -> create("an-own-key-with-at-least-32-characters", "prod")).doesNotThrowAnyException();
        assertThatCode(() -> create(JwtUtil.PUBLIC_DEV_SECRET)).doesNotThrowAnyException();
    }

    /** Changing the default in application.yml without the constant would silently disable the check. */
    @Test
    void guarded_key_is_the_default_in_application_yml() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new FileSystemResource("src/main/resources/application.yml"));
        assertThat(yaml.getObject().getProperty("app.jwt.secret")).isEqualTo("${JWT_SECRET:" + JwtUtil.PUBLIC_DEV_SECRET + "}");
    }
}
