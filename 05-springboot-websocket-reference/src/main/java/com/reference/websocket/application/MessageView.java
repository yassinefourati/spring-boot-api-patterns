package com.reference.websocket.application;

import com.reference.websocket.domain.ChatMessage;

import java.time.Instant;

/** Wire format for every chat message, whether it arrives over STOMP or REST. */
public record MessageView(String id, String type, String room, String sender, String recipient,
                          String content, Instant timestamp) {

    public static MessageView of(ChatMessage m, String roomSlug) {
        return new MessageView(m.getId().toString(), m.getType().name(), roomSlug, m.getSender(),
            m.getRecipient(), m.getContent(), m.getCreatedAt());
    }
}
