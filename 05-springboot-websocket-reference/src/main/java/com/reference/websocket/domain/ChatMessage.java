package com.reference.websocket.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** One table for room messages, private messages and announcements (see V2 check constraint). */
@Entity
@Table(name = "chat_messages")
public class ChatMessage {

    public enum Type { TEXT, PRIVATE, ANNOUNCEMENT }

    @Id
    private UUID id;

    @Column(name = "room_id")
    private UUID roomId;

    @Column(nullable = false, length = 100)
    private String sender;

    @Column(length = 100)
    private String recipient;

    @Column(nullable = false, length = 2000)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Type type;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ChatMessage() {}

    private ChatMessage(UUID roomId, String sender, String recipient, String content, Type type) {
        this.id = UUID.randomUUID();
        this.roomId = roomId;
        this.sender = sender;
        this.recipient = recipient;
        this.content = content;
        this.type = type;
        this.createdAt = Instant.now();
    }

    public static ChatMessage inRoom(UUID roomId, String sender, String content) {
        return new ChatMessage(roomId, sender, null, content, Type.TEXT);
    }

    public static ChatMessage direct(String sender, String recipient, String content) {
        return new ChatMessage(null, sender, recipient, content, Type.PRIVATE);
    }

    public static ChatMessage announcement(String sender, String content) {
        return new ChatMessage(null, sender, null, content, Type.ANNOUNCEMENT);
    }

    public UUID getId() { return id; }
    public UUID getRoomId() { return roomId; }
    public String getSender() { return sender; }
    public String getRecipient() { return recipient; }
    public String getContent() { return content; }
    public Type getType() { return type; }
    public Instant getCreatedAt() { return createdAt; }
}
