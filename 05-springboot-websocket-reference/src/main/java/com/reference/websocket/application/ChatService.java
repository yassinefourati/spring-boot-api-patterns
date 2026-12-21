package com.reference.websocket.application;

import com.reference.websocket.domain.ChatMessage;
import com.reference.websocket.domain.ChatMessageRepository;
import com.reference.websocket.domain.ChatRoom;
import com.reference.websocket.domain.ChatRoomRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Use cases for rooms, room messages, private messages and announcements.
 * Every message is persisted first and broadcast only after the insert succeeds,
 * so a client that reloads history never misses a message it saw live.
 *
 * Errors: unknown room/user → NoSuchElementException (404),
 *         bad input → IllegalArgumentException (400),
 *         duplicate room → IllegalStateException (409).
 */
@Service
public class ChatService {

    public static final int MAX_CONTENT = 2000;

    private final ChatRoomRepository rooms;
    private final ChatMessageRepository messages;
    private final Broadcaster broadcaster;
    private final PresenceTracker presence;
    private final UserDirectory users;
    private final int maxPage;

    public ChatService(ChatRoomRepository rooms, ChatMessageRepository messages, Broadcaster broadcaster,
                       PresenceTracker presence, UserDirectory users,
                       @Value("${app.websocket.history-max-page:100}") int maxPage) {
        this.rooms = rooms;
        this.messages = messages;
        this.broadcaster = broadcaster;
        this.presence = presence;
        this.users = users;
        this.maxPage = maxPage;
    }

    // ── Rooms ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<RoomView> listRooms() {
        return rooms.findAllByOrderByNameAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public RoomView getRoom(String slug) { return view(room(slug)); }

    @Transactional
    public RoomView createRoom(String slug, String name, String description, String createdBy) {
        if (slug == null || !slug.matches("[a-z0-9-]{2,50}"))
            throw new IllegalArgumentException("slug must be 2-50 characters of a-z, 0-9 or '-'");
        if (name == null || name.isBlank() || name.length() > 100)
            throw new IllegalArgumentException("name is required (max 100 characters)");
        if (rooms.existsBySlug(slug)) throw new IllegalStateException("Room already exists: " + slug);
        ChatRoom room = rooms.save(new ChatRoom(slug, name.trim(), description, createdBy));
        broadcaster.activity("ROOM_CREATED", createdBy + " created #" + slug);
        return view(room);
    }

    @Transactional
    public void deleteRoom(String slug, String deletedBy) {
        ChatRoom room = room(slug);
        rooms.delete(room);                 // messages removed by ON DELETE CASCADE
        presence.forgetRoom(slug);
        broadcaster.activity("ROOM_DELETED", deletedBy + " deleted #" + slug);
    }

    // ── Messages ─────────────────────────────────────────────────────────

    @Transactional
    public MessageView postToRoom(String slug, String sender, String content) {
        ChatRoom room = room(slug);
        MessageView view = MessageView.of(messages.save(ChatMessage.inRoom(room.getId(), sender, clean(content))), slug);
        broadcaster.roomMessage(slug, view);
        return view;
    }

    @Transactional
    public MessageView sendPrivate(String sender, String recipient, String content) {
        if (recipient == null || !users.exists(recipient)) throw new NoSuchElementException("Unknown user: " + recipient);
        if (recipient.equals(sender)) throw new IllegalArgumentException("You cannot send a private message to yourself");
        MessageView view = MessageView.of(messages.save(ChatMessage.direct(sender, recipient, clean(content))), null);
        broadcaster.privateMessage(view);
        return view;
    }

    @Transactional
    public MessageView announce(String sender, String content) {
        MessageView view = MessageView.of(messages.save(ChatMessage.announcement(sender, clean(content))), null);
        broadcaster.announcement(view);
        return view;
    }

    public void notifyUser(String from, String username, String level, String message) {
        if (!users.exists(username)) throw new NoSuchElementException("Unknown user: " + username);
        broadcaster.notification(username, level, clean(message), from);
    }

    // ── History (newest page first, returned oldest→newest for rendering) ─

    @Transactional(readOnly = true)
    public List<MessageView> roomHistory(String slug, Instant before, int limit) {
        ChatRoom room = room(slug);
        return chronological(messages.roomHistory(room.getId(), cursor(before), page(limit)), slug);
    }

    @Transactional(readOnly = true)
    public List<MessageView> conversation(String me, String other, Instant before, int limit) {
        if (!users.exists(other)) throw new NoSuchElementException("Unknown user: " + other);
        return chronological(messages.conversation(me, other, cursor(before), page(limit)), null);
    }

    @Transactional(readOnly = true)
    public List<MessageView> announcements(Instant before, int limit) {
        return chronological(messages.announcements(cursor(before), page(limit)), null);
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private ChatRoom room(String slug) {
        return rooms.findBySlug(slug).orElseThrow(() -> new NoSuchElementException("Room not found: " + slug));
    }

    private RoomView view(ChatRoom r) {
        return new RoomView(r.getSlug(), r.getName(), r.getDescription(), r.getCreatedBy(), r.getCreatedAt(),
            presence.onlineIn(r.getSlug()));
    }

    private static String clean(String content) {
        String c = content == null ? "" : content.strip();
        if (c.isEmpty()) throw new IllegalArgumentException("content must not be blank");
        if (c.length() > MAX_CONTENT) throw new IllegalArgumentException("content must be at most " + MAX_CONTENT + " characters");
        return c;
    }

    private PageRequest page(int limit) {
        if (limit < 1 || limit > maxPage) throw new IllegalArgumentException("limit must be between 1 and " + maxPage);
        return PageRequest.of(0, limit);
    }

    private static Instant cursor(Instant before) { return before == null ? Instant.now().plusSeconds(1) : before; }

    private static List<MessageView> chronological(List<ChatMessage> newestFirst, String slug) {
        List<MessageView> out = new ArrayList<>(newestFirst.size());
        for (int i = newestFirst.size() - 1; i >= 0; i--) out.add(MessageView.of(newestFirst.get(i), slug));
        return out;
    }
}
