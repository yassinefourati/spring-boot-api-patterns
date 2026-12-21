package com.reference.sse.api;

import com.reference.sse.application.Channel;
import com.reference.sse.application.SseHub;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.security.Principal;

/**
 * The three event streams. Browsers use EventSource, which cannot set headers, so these
 * endpoints also accept the JWT as ?access_token=... (keep tokens short-lived; query strings
 * can appear in proxy logs). Non-browser clients should send Authorization: Bearer.
 *
 * Reconnects: EventSource re-sends the last id as Last-Event-ID; missed events are replayed.
 * A client that opens a brand-new EventSource (e.g. with a refreshed token) can pass ?lastEventId= instead.
 * Too many open streams for one user → 429.
 */
@RestController
@RequestMapping("/api/v1/sse")
@Tag(name = "Streams", description = "text/event-stream endpoints")
public class StreamController {

    private final SseHub hub;

    public StreamController(SseHub hub) { this.hub = hub; }

    @GetMapping(value = "/metrics", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "JVM metrics every few seconds (event: metrics)")
    public ResponseEntity<SseEmitter> metrics(Principal user, @Parameter(hidden = true)
                                              @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
                                              @RequestParam(value = "lastEventId", required = false) String lastEventIdParam) {
        return open(Channel.METRICS, user, lastEventId != null ? lastEventId : lastEventIdParam);
    }

    @GetMapping(value = "/notifications", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Broadcast and personal notifications (event: notification)")
    public ResponseEntity<SseEmitter> notifications(Principal user, @Parameter(hidden = true)
                                                    @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
                                              @RequestParam(value = "lastEventId", required = false) String lastEventIdParam) {
        return open(Channel.NOTIFICATIONS, user, lastEventId != null ? lastEventId : lastEventIdParam);
    }

    @GetMapping(value = "/audit", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Live audit log (event: audit) — ADMIN")
    public ResponseEntity<SseEmitter> audit(Principal user, @Parameter(hidden = true)
                                            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
                                              @RequestParam(value = "lastEventId", required = false) String lastEventIdParam) {
        return open(Channel.AUDIT, user, lastEventId != null ? lastEventId : lastEventIdParam);
    }

    private ResponseEntity<SseEmitter> open(Channel channel, Principal user, String lastEventId) {
        if (!hub.canSubscribe(user.getName())) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "30").build();
        }
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header("X-Accel-Buffering", "no")          // stop nginx from buffering the stream
            .contentType(MediaType.TEXT_EVENT_STREAM)
            .body(hub.subscribe(channel, user.getName(), lastEventId));
    }
}
