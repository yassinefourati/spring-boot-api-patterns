package com.reference.websocket.application;

import java.time.Instant;

public record RoomView(String slug, String name, String description, String createdBy,
                       Instant createdAt, int online) {}
