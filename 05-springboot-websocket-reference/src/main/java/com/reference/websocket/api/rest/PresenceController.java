package com.reference.websocket.api.rest;

import com.reference.websocket.application.PresenceTracker;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Presence")
@SecurityRequirement(name = "bearerAuth")
public class PresenceController {

    private final PresenceTracker presence;

    public PresenceController(PresenceTracker presence) { this.presence = presence; }

    @GetMapping("/presence")
    @Operation(summary = "Users currently connected, with session count and rooms")
    public List<Map<String, Object>> online() { return presence.snapshot(); }

    @GetMapping("/me")
    public Map<String, Object> me(Principal user) {
        return Map.of("username", user.getName(), "online", presence.isOnline(user.getName()));
    }
}
