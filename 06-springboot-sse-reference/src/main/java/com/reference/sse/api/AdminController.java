package com.reference.sse.api;

import com.reference.sse.application.AuditService;
import com.reference.sse.application.NotificationService;
import com.reference.sse.application.SseHub;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/** Server-side triggers. /admin/** is ADMIN-only in SecurityConfig. */
@RestController
@RequestMapping("/admin")
@Tag(name = "Admin", description = "Publish events and manage open streams (ADMIN)")
public class AdminController {

    public record NotificationRequest(@NotBlank @Size(max = 1000) String message,
                                      @Pattern(regexp = "INFO|SUCCESS|WARN|ERROR") String level,
                                      @Size(max = 100) String username) {}

    public record AuditRequest(@NotBlank @Pattern(regexp = "[A-Z_]{2,100}") String action,
                               @Size(max = 100) String resourceType,
                               @Size(max = 255) String resourceId,
                               Map<String, Object> details) {}

    private final NotificationService notifications;
    private final AuditService audit;
    private final SseHub hub;

    public AdminController(NotificationService notifications, AuditService audit, SseHub hub) {
        this.notifications = notifications;
        this.audit = audit;
        this.hub = hub;
    }

    @PostMapping("/notifications")
    @Operation(summary = "Send a notification to everyone, or to one user when 'username' is set")
    public ResponseEntity<Map<String, Object>> notify(@Valid @RequestBody NotificationRequest req, Principal admin) {
        String target = req.username() == null || req.username().isBlank() ? null : req.username();
        return ResponseEntity.accepted().body(
            notifications.send(admin.getName(), target, req.level() == null ? "INFO" : req.level(), req.message()));
    }

    @PostMapping("/audit")
    @Operation(summary = "Record an audit event (actor = caller) and stream it")
    public ResponseEntity<Map<String, Object>> audit(@Valid @RequestBody AuditRequest req, Principal admin) {
        return ResponseEntity.status(201).body(
            audit.record(admin.getName(), req.action(), req.resourceType(), req.resourceId(), req.details()));
    }

    @GetMapping("/streams")
    @Operation(summary = "Connection counts per channel and user")
    public Map<String, Object> stats() { return hub.stats(); }

    @GetMapping("/streams/subscribers")
    public List<Map<String, Object>> subscribers() { return hub.list(); }

    @DeleteMapping("/streams/subscribers/{id}")
    @Operation(summary = "Close one stream (the browser will reconnect unless it was closed by the user)")
    public ResponseEntity<Void> disconnect(@PathVariable String id) {
        if (!hub.disconnect(id)) throw new NoSuchElementException("No open stream with id " + id);
        return ResponseEntity.noContent().build();
    }
}
