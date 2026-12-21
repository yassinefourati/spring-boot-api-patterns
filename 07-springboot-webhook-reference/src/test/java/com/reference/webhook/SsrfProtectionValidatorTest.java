package com.reference.webhook;

import com.reference.webhook.infrastructure.security.SsrfProtectionValidator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SsrfProtectionValidatorTest {

    private final SsrfProtectionValidator strict = new SsrfProtectionValidator(false);
    private final SsrfProtectionValidator dev = new SsrfProtectionValidator(true);

    @ParameterizedTest
    @ValueSource(strings = {
        "http://127.0.0.1/x", "http://localhost/x", "http://10.0.0.5/x", "http://192.168.1.1/x",
        "http://172.16.0.1/x", "http://100.64.0.1/x", "http://[::1]/x", "http://[fd00::1]/x",
        "http://169.254.169.254/latest", "http://0.0.0.0/", "ftp://example.com/x", "http://u:p@example.com/"})
    void strict_mode_blocks_private_and_reserved_targets(String url) {
        assertThatThrownBy(() -> strict.validate(url)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:8080/hook", "http://localhost/hook"})
    void dev_mode_allows_loopback(String url) {
        assertThatCode(() -> dev.validate(url)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://169.254.169.254/", "http://metadata.google.internal/", "http://0.0.0.0/"})
    void metadata_and_unspecified_are_blocked_even_in_dev_mode(String url) {
        assertThatThrownBy(() -> dev.validate(url)).isInstanceOf(IllegalArgumentException.class);
    }
}
