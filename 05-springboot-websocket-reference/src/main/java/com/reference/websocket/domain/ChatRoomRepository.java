package com.reference.websocket.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChatRoomRepository extends JpaRepository<ChatRoom, UUID> {
    Optional<ChatRoom> findBySlug(String slug);
    boolean existsBySlug(String slug);
    List<ChatRoom> findAllByOrderByNameAsc();
}
