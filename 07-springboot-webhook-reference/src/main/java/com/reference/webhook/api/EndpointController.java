package com.reference.webhook.api;

import com.reference.webhook.application.EndpointService;
import com.reference.webhook.application.EventPublisher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/webhooks/endpoints")
@Tag(name = "Endpoints", description = "Register subscriber URLs (ADMIN)")
public class EndpointController {

    public record CreateEndpoint(@NotBlank @Size(max = 255) String name,
                                 @NotBlank @Size(max = 2048) String url,
                                 @NotEmpty List<@NotBlank String> events,
                                 @Size(max = 1000) String description) {}

    public record UpdateEndpoint(@Size(max = 255) String name, @Size(max = 2048) String url,
                                 List<@NotBlank String> events, @Size(max = 1000) String description, Boolean active) {}

    private final EndpointService service;
    private final EventPublisher publisher;

    public EndpointController(EndpointService service, EventPublisher publisher) {
        this.service = service;
        this.publisher = publisher;
    }

    @PostMapping
    @Operation(summary = "Register an endpoint. The signing secret is returned ONCE in the response.")
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody CreateEndpoint req) {
        Map<String, Object> created = service.create(req.name(), req.url(), req.events(), req.description());
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
            .buildAndExpand(created.get("id")).toUri()).body(created);
    }

    @GetMapping
    public List<Map<String, Object>> list() { return service.list(); }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable UUID id) { return service.find(id); }

    @PatchMapping("/{id}")
    @Operation(summary = "Partial update; set active=false to pause deliveries")
    public Map<String, Object> update(@PathVariable UUID id, @Valid @RequestBody UpdateEndpoint req) {
        return service.update(id, req.name(), req.url(), req.events(), req.description(), req.active());
    }

    @PostMapping("/{id}/rotate-secret")
    @Operation(summary = "Generate a new signing secret (returned once)")
    public Map<String, Object> rotate(@PathVariable UUID id) { return service.rotateSecret(id); }

    @PostMapping("/{id}/test")
    @Operation(summary = "Send a webhook.ping event to this endpoint")
    public ResponseEntity<EventPublisher.Published> test(@PathVariable UUID id) {
        return ResponseEntity.accepted().body(publisher.ping(service.entity(id)));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete the endpoint and its delivery history")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
