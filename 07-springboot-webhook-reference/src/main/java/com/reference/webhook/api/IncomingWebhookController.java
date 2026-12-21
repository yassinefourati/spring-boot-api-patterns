package com.reference.webhook.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.reference.webhook.application.IncomingWebhookService;
import com.reference.webhook.application.IncomingWebhookService.Receipt;
import com.reference.webhook.application.WebhookProperties;
import com.reference.webhook.infrastructure.security.WebhookSignatureVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public receivers for provider webhooks. Authentication is the HMAC signature, not a JWT.
 * Responses: 202 accepted (stored), 200 duplicate (already stored — providers retry on timeouts),
 * 400 malformed, 401 bad/missing/expired signature, 404 unknown generic source, 413 too large.
 * The raw body is read as a String so the signature is checked over the exact bytes received.
 */
@RestController
@RequestMapping("/webhooks/incoming")
@Tag(name = "Incoming webhooks", description = "Signature-verified receivers (no JWT)")
@SecurityRequirements
public class IncomingWebhookController {

    private static final Logger log = LoggerFactory.getLogger(IncomingWebhookController.class);

    private final WebhookSignatureVerifier verifier;
    private final IncomingWebhookService service;
    private final WebhookProperties.Incoming cfg;
    private final ObjectMapper json;

    public IncomingWebhookController(WebhookSignatureVerifier verifier, IncomingWebhookService service,
                                     WebhookProperties props, ObjectMapper json) {
        this.verifier = verifier;
        this.service = service;
        this.cfg = props.incoming();
        this.json = json;
    }

    @PostMapping("/github")
    @Operation(summary = "GitHub: X-Hub-Signature-256, X-GitHub-Event, X-GitHub-Delivery")
    public ResponseEntity<?> github(@RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
                                    @RequestHeader(value = "X-GitHub-Event", required = false) String event,
                                    @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
                                    @RequestBody(required = false) String payload) {
        ResponseEntity<?> early = precheck(payload);
        if (early != null) return early;
        if (!verifier.verifyGitHub(payload, signature, cfg.githubSecret())) return unauthorized("github");
        if (event == null || deliveryId == null)
            return problem(HttpStatus.BAD_REQUEST, "X-GitHub-Event and X-GitHub-Delivery headers are required");
        return accepted(service.receive("github", deliveryId, event, payload));
    }

    @PostMapping("/stripe")
    @Operation(summary = "Stripe: Stripe-Signature: t=<ts>,v1=<hmac>; id and type read from the body")
    public ResponseEntity<?> stripe(@RequestHeader(value = "Stripe-Signature", required = false) String signature,
                                    @RequestBody(required = false) String payload) {
        ResponseEntity<?> early = precheck(payload);
        if (early != null) return early;
        if (!verifier.verifyStripe(payload, signature, cfg.stripeSecret(), cfg.stripeTolerance().toSeconds()))
            return unauthorized("stripe");
        JsonNode body;
        try { body = json.readTree(payload); } catch (Exception e) { return problem(HttpStatus.BAD_REQUEST, "Payload is not valid JSON"); }
        String id = body.path("id").asText(null);
        String type = body.path("type").asText(null);
        if (id == null || type == null) return problem(HttpStatus.BAD_REQUEST, "Stripe event must contain 'id' and 'type'");
        return accepted(service.receive("stripe", id, type, payload));
    }

    @PostMapping("/{source}")
    @Operation(summary = "Generic partner: X-Webhook-Id, X-Webhook-Event, X-Webhook-Timestamp, X-Webhook-Signature: sha256=hmac(timestamp + '.' + body)")
    public ResponseEntity<?> generic(@PathVariable String source,
                                     @RequestHeader(value = "X-Webhook-Signature", required = false) String signature,
                                     @RequestHeader(value = "X-Webhook-Timestamp", required = false) String timestamp,
                                     @RequestHeader(value = "X-Webhook-Event", required = false) String event,
                                     @RequestHeader(value = "X-Webhook-Id", required = false) String id,
                                     @RequestBody(required = false) String payload) {
        String secret = cfg.sources().get(source);
        if (secret == null) return problem(HttpStatus.NOT_FOUND, "Unknown webhook source: " + source);
        ResponseEntity<?> early = precheck(payload);
        if (early != null) return early;
        if (!verifier.verifyGeneric(payload, signature, timestamp, secret, cfg.stripeTolerance().toSeconds()))
            return unauthorized(source);
        if (event == null || id == null) return problem(HttpStatus.BAD_REQUEST, "X-Webhook-Event and X-Webhook-Id headers are required");
        return accepted(service.receive(source, id, event, payload));
    }

    private ResponseEntity<?> precheck(String payload) {
        if (payload == null || payload.isBlank()) return problem(HttpStatus.BAD_REQUEST, "Request body is required");
        if (payload.getBytes(StandardCharsets.UTF_8).length > cfg.maxPayloadBytes())
            return problem(HttpStatus.PAYLOAD_TOO_LARGE, "Payload exceeds " + cfg.maxPayloadBytes() + " bytes");
        return null;
    }

    private static ResponseEntity<?> accepted(Receipt r) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", r.id());
        body.put("status", r.duplicate() ? "duplicate" : "accepted");
        body.put("processed", r.processed());
        if (r.error() != null) body.put("processingError", r.error());
        return ResponseEntity.status(r.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED).body(body);
    }

    private static ResponseEntity<?> unauthorized(String source) {
        log.warn("Rejected {} webhook: invalid signature", source);
        return problem(HttpStatus.UNAUTHORIZED, "Invalid or missing signature");
    }

    private static ResponseEntity<?> problem(HttpStatus status, String detail) {
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
    }
}
