package com.reference.webhook.infrastructure.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * HMAC-SHA256 signature verification for incoming webhooks.
 * Supports GitHub (X-Hub-Signature-256) and Stripe (Stripe-Signature) formats.
 */
@Component
public class WebhookSignatureVerifier {

    private static final Logger log = LoggerFactory.getLogger(WebhookSignatureVerifier.class);
    private static final String HMAC_SHA256 = "HmacSHA256";

    /**
     * Verify GitHub webhook signature.
     * GitHub sends: X-Hub-Signature-256: sha256=<hex-signature>
     */
    public boolean verifyGitHub(String payload, String signatureHeader, String secret) {
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) return false;
        String receivedSig = signatureHeader.substring(7);
        String expectedSig = computeHmacHex(payload, secret);
        return MessageDigest.isEqual(receivedSig.getBytes(StandardCharsets.UTF_8),
                                     expectedSig.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Verify Stripe webhook signature.
     * Stripe sends: Stripe-Signature: t=<timestamp>,v1=<hex-signature>
     */
    public boolean verifyStripe(String payload, String signatureHeader, String secret) {
        return verifyStripe(payload, signatureHeader, secret, 300);
    }

    /** Stripe may send several v1= signatures while a secret is being rolled; any match is accepted. */
    public boolean verifyStripe(String payload, String signatureHeader, String secret, long toleranceSeconds) {
        if (signatureHeader == null) return false;
        String timestamp = null;
        java.util.List<String> signatures = new java.util.ArrayList<>();
        for (String part : signatureHeader.split(",")) {
            String p = part.trim();
            if (p.startsWith("t=")) timestamp = p.substring(2);
            if (p.startsWith("v1=")) signatures.add(p.substring(3));
        }
        if (timestamp == null || signatures.isEmpty()) return false;
        long eventTime;
        try { eventTime = Long.parseLong(timestamp); } catch (NumberFormatException e) { return false; }
        if (Math.abs(System.currentTimeMillis() / 1000 - eventTime) > toleranceSeconds) {
            log.warn("Stripe webhook timestamp outside tolerance: {}", timestamp);   // replay protection
            return false;
        }
        byte[] expected = computeHmacHex(timestamp + "." + payload, secret).getBytes(StandardCharsets.UTF_8);
        return signatures.stream().anyMatch(sig -> MessageDigest.isEqual(sig.getBytes(StandardCharsets.UTF_8), expected));
    }

    /**
     * Verify a generic partner webhook: X-Webhook-Signature: sha256=<hex hmac of "timestamp.body">,
     * X-Webhook-Timestamp: <epoch seconds>. Same scheme this service uses for its own outgoing webhooks.
     */
    public boolean verifyGeneric(String payload, String signatureHeader, String timestampHeader, String secret,
                                 long toleranceSeconds) {
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=") || timestampHeader == null) return false;
        long ts;
        try { ts = Long.parseLong(timestampHeader.trim()); } catch (NumberFormatException e) { return false; }
        if (Math.abs(System.currentTimeMillis() / 1000 - ts) > toleranceSeconds) return false;
        String expected = computeHmacHex(ts + "." + payload, secret);
        return MessageDigest.isEqual(signatureHeader.substring(7).getBytes(StandardCharsets.UTF_8),
                                     expected.getBytes(StandardCharsets.UTF_8));
    }

    /** Signature for an outgoing delivery: sha256=<hex hmac of "timestamp.body">. */
    public String signOutgoing(long epochSeconds, String payload, String secret) {
        return "sha256=" + computeHmacHex(epochSeconds + "." + payload, secret);
    }

    /**
     * Compute HMAC-SHA256 signature for outgoing webhooks.
     */
    public String computeOutgoingSignature(String payload, String secret) {
        return "sha256=" + computeHmacHex(payload, secret);
    }

    private String computeHmacHex(String data, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 computation failed", e);
        }
    }
}
