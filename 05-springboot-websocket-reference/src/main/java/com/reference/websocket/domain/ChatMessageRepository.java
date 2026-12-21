package com.reference.websocket.domain;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, UUID> {

    @Query("""
        select m from ChatMessage m
        where m.roomId = :roomId and m.createdAt < :before
        order by m.createdAt desc""")
    List<ChatMessage> roomHistory(@Param("roomId") UUID roomId, @Param("before") Instant before, Pageable page);

    @Query("""
        select m from ChatMessage m
        where m.type = com.reference.websocket.domain.ChatMessage.Type.PRIVATE
          and ((m.sender = :a and m.recipient = :b) or (m.sender = :b and m.recipient = :a))
          and m.createdAt < :before
        order by m.createdAt desc""")
    List<ChatMessage> conversation(@Param("a") String a, @Param("b") String b, @Param("before") Instant before, Pageable page);

    @Query("""
        select m from ChatMessage m
        where m.type = com.reference.websocket.domain.ChatMessage.Type.ANNOUNCEMENT and m.createdAt < :before
        order by m.createdAt desc""")
    List<ChatMessage> announcements(@Param("before") Instant before, Pageable page);
}
