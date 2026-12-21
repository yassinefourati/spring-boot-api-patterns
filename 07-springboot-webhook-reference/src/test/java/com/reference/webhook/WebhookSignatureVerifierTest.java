package com.reference.webhook;

import com.reference.webhook.infrastructure.security.WebhookSignatureVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookSignatureVerifierTest {

    private WebhookSignatureVerifier verifier;

    @BeforeEach
    void setUp() { verifier = new WebhookSignatureVerifier(); }

    @Test
    void shouldVerifyValidGitHubSignature() {
        String secret = "mysecret";
        String payload = "{\"action\":\"push\"}";
        String signature = verifier.computeOutgoingSignature(payload, secret);
        // computeOutgoingSignature returns "sha256=<hex>"
        assertThat(verifier.verifyGitHub(payload, signature, secret)).isTrue();
    }

    @Test
    void shouldRejectInvalidGitHubSignature() {
        assertThat(verifier.verifyGitHub("payload", "sha256=invalidsig", "secret")).isFalse();
    }

    @Test
    void shouldRejectMissingSignature() {
        assertThat(verifier.verifyGitHub("payload", null, "secret")).isFalse();
    }

    @Test
    void shouldComputeConsistentSignature() {
        String payload = "test-payload";
        String secret = "test-secret";
        String sig1 = verifier.computeOutgoingSignature(payload, secret);
        String sig2 = verifier.computeOutgoingSignature(payload, secret);
        assertThat(sig1).isEqualTo(sig2);
    }
}
