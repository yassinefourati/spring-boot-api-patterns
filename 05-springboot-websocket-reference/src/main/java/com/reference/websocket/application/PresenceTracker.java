package com.reference.websocket.application;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.security.Principal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side source of truth for who is online and which room each session is in.
 * A user is ONLINE while at least one of their sessions is connected (multiple tabs are fine).
 * Single-instance only: with several instances, move this state to Redis and use a broker relay.
 */
@Component
public class PresenceTracker {

    private final Map<String, Set<String>> sessionsByUser = new ConcurrentHashMap<>();
    private final Map<String, String> roomBySession = new ConcurrentHashMap<>();
    private final Map<String, String> userBySession = new ConcurrentHashMap<>();
    private final Broadcaster broadcaster;

    public PresenceTracker(Broadcaster broadcaster) { this.broadcaster = broadcaster; }

    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        Principal user = event.getUser();
        String sessionId = (String) event.getMessage().getHeaders().get("simpSessionId");
        if (user == null || sessionId == null) return;
        userBySession.put(sessionId, user.getName());
        boolean first;
        synchronized (sessionsByUser) {
            Set<String> sessions = sessionsByUser.computeIfAbsent(user.getName(), k -> ConcurrentHashMap.newKeySet());
            first = sessions.isEmpty();
            sessions.add(sessionId);
        }
        if (first) broadcaster.globalPresence(user.getName(), true);
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        String sessionId = event.getSessionId();
        String username = userBySession.remove(sessionId);
        if (username == null) return;
        String room = roomBySession.remove(sessionId);
        if (room != null && !inRoom(username, room)) broadcaster.roomPresence(room, username, false);
        boolean last;
        synchronized (sessionsByUser) {
            Set<String> sessions = sessionsByUser.getOrDefault(username, Set.of());
            sessions.remove(sessionId);
            last = sessions.isEmpty();
            if (last) sessionsByUser.remove(username);
        }
        if (last) broadcaster.globalPresence(username, false);
    }

    /** Moves a session into a room; returns the previous room (or null). */
    public String join(String sessionId, String username, String room) {
        String previous = roomBySession.put(sessionId, room);
        if (Objects.equals(previous, room)) return previous;
        if (previous != null && !inRoom(username, previous)) broadcaster.roomPresence(previous, username, false);
        if (countSessionsInRoom(username, room) == 1) broadcaster.roomPresence(room, username, true);
        return previous;
    }

    public void leave(String sessionId, String username, String room) {
        if (roomBySession.remove(sessionId, room) && !inRoom(username, room)) broadcaster.roomPresence(room, username, false);
    }

    public boolean isOnline(String username) { return sessionsByUser.containsKey(username); }

    public List<Map<String, Object>> snapshot() {
        List<Map<String, Object>> out = new ArrayList<>();
        new TreeMap<>(sessionsByUser).forEach((user, sessions) -> {
            Set<String> rooms = new TreeSet<>();
            sessions.forEach(s -> Optional.ofNullable(roomBySession.get(s)).ifPresent(rooms::add));
            out.add(Map.of("username", user, "sessions", sessions.size(), "rooms", rooms));
        });
        return out;
    }

    public int onlineIn(String room) {
        Set<String> users = new HashSet<>();
        roomBySession.forEach((session, r) -> { if (r.equals(room)) Optional.ofNullable(userBySession.get(session)).ifPresent(users::add); });
        return users.size();
    }

    public void forgetRoom(String room) { roomBySession.values().removeIf(room::equals); }

    private boolean inRoom(String username, String room) { return countSessionsInRoom(username, room) > 0; }

    private long countSessionsInRoom(String username, String room) {
        return roomBySession.entrySet().stream()
            .filter(e -> e.getValue().equals(room) && username.equals(userBySession.get(e.getKey())))
            .count();
    }
}
