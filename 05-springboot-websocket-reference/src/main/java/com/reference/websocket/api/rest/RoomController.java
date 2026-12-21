package com.reference.websocket.api.rest;

import com.reference.websocket.api.ws.ChatController.SendMessage;
import com.reference.websocket.application.ChatService;
import com.reference.websocket.application.MessageView;
import com.reference.websocket.application.RoomView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.security.Principal;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@Validated
@Tag(name = "Rooms & history", description = "REST companion to the STOMP API: rooms, message history, posting from integrations")
@SecurityRequirement(name = "bearerAuth")
public class RoomController {

    public record CreateRoomRequest(
        @NotBlank @Pattern(regexp = "[a-z0-9-]{2,50}", message = "2-50 characters of a-z, 0-9 or '-'") String slug,
        @NotBlank @Size(max = 100) String name,
        @Size(max = 255) String description) {}

    private final ChatService chat;

    public RoomController(ChatService chat) { this.chat = chat; }

    @GetMapping("/rooms")
    @Operation(summary = "List rooms with the number of users currently in each")
    public List<RoomView> rooms() { return chat.listRooms(); }

    @GetMapping("/rooms/{slug}")
    public RoomView room(@PathVariable String slug) { return chat.getRoom(slug); }

    @PostMapping("/rooms")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create a room (ADMIN)")
    public ResponseEntity<RoomView> create(@Valid @RequestBody CreateRoomRequest req, Principal user) {
        RoomView room = chat.createRoom(req.slug(), req.name(), req.description(), user.getName());
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
            .path("/{slug}").buildAndExpand(room.slug()).toUri()).body(room);
    }

    @DeleteMapping("/rooms/{slug}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete a room and its messages (ADMIN)")
    public ResponseEntity<Void> delete(@PathVariable String slug, Principal user) {
        chat.deleteRoom(slug, user.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/rooms/{slug}/messages")
    @Operation(summary = "Room history, oldest→newest. Page backwards with ?before=<timestamp of first message>")
    public List<MessageView> history(@PathVariable String slug,
                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant before,
                                     @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return chat.roomHistory(slug, before, limit);
    }

    @PostMapping("/rooms/{slug}/messages")
    @Operation(summary = "Post to a room over HTTP (delivered live to WebSocket subscribers)")
    public ResponseEntity<MessageView> post(@PathVariable String slug, @Valid @RequestBody SendMessage body, Principal user) {
        MessageView m = chat.postToRoom(slug, user.getName(), body.content());
        return ResponseEntity.status(201).body(m);
    }

    @GetMapping("/conversations/{username}")
    @Operation(summary = "My private conversation with another user, oldest→newest")
    public List<MessageView> conversation(@PathVariable String username, Principal user,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant before,
                                          @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limit) {
        return chat.conversation(user.getName(), username, before, limit);
    }

    @GetMapping("/announcements")
    public List<MessageView> announcements(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant before,
                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return chat.announcements(before, limit);
    }
}
