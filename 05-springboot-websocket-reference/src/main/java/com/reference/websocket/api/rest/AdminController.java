package com.reference.websocket.api.rest;

import com.reference.websocket.api.ws.SessionRegistry;
import com.reference.websocket.application.ChatService;
import com.reference.websocket.application.MessageView;
import com.reference.websocket.application.UserDirectory;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Map;
import java.util.NoSuchElementException;

/** Server-initiated pushes. Path is ADMIN-only in SecurityConfig. */
@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin push", description = "Trigger server → client pushes (ADMIN)")
@SecurityRequirement(name = "bearerAuth")
public class AdminController {

    public record AnnouncementRequest(@NotBlank @Size(max = 2000) String message) {}

    public record NotificationRequest(@NotBlank String username,
                                      @NotBlank @Size(max = 2000) String message,
                                      @Pattern(regexp = "INFO|SUCCESS|WARN|ERROR") String level) {}

    private final ChatService chat;
    private final SessionRegistry sessions;
    private final UserDirectory users;

    public AdminController(ChatService chat, SessionRegistry sessions, UserDirectory users) {
        this.chat = chat;
        this.sessions = sessions;
        this.users = users;
    }

    @PostMapping("/announcements")
    @Operation(summary = "Broadcast an announcement to every connected client (stored in history)")
    public ResponseEntity<MessageView> announce(@Valid @RequestBody AnnouncementRequest req, Principal admin) {
        return ResponseEntity.status(201).body(chat.announce(admin.getName(), req.message()));
    }

    @PostMapping("/notifications")
    @Operation(summary = "Push a notification to one user's sessions (not stored)")
    public ResponseEntity<Map<String, Object>> notifyUser(@Valid @RequestBody NotificationRequest req, Principal admin) {
        String level = req.level() == null ? "INFO" : req.level();
        chat.notifyUser(admin.getName(), req.username(), level, req.message());
        return ResponseEntity.accepted().body(Map.of("status", "sent", "to", req.username(), "level", level));
    }

    @PostMapping("/users/{username}/disconnect")
    @Operation(summary = "Force-close every WebSocket session of a user")
    public Map<String, Object> disconnect(@PathVariable String username) {
        if (!users.exists(username)) throw new NoSuchElementException("Unknown user: " + username);
        return Map.of("username", username, "sessionsClosed", sessions.disconnect(username));
    }
}
