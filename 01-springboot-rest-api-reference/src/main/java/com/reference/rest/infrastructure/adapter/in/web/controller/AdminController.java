package com.reference.rest.infrastructure.adapter.in.web.controller;

import com.reference.rest.application.port.in.AuthUseCase;
import com.reference.rest.application.port.in.UserUseCase;
import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.PageResponse;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.UserResponse;
import com.reference.rest.infrastructure.adapter.in.web.mapper.UserWebMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Admin", description = "System stats, user search, audit trail, incident response")
public class AdminController {

    private final UserUseCase userUseCase;
    private final AuthUseCase authUseCase;
    private final UserWebMapper userWebMapper;
    private final JdbcTemplate jdbc;

    public AdminController(UserUseCase userUseCase, AuthUseCase authUseCase, UserWebMapper userWebMapper, JdbcTemplate jdbc) {
        this.userUseCase = userUseCase;
        this.authUseCase = authUseCase;
        this.userWebMapper = userWebMapper;
        this.jdbc = jdbc;
    }

    @GetMapping("/stats")
    @Operation(summary = "JVM and database statistics")
    public ResponseEntity<Map<String, Object>> stats() {
        MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
        Map<String, Object> jvm = new LinkedHashMap<>();
        jvm.put("heapUsedMb", mem.getHeapMemoryUsage().getUsed() / 1_048_576);
        jvm.put("heapMaxMb", mem.getHeapMemoryUsage().getMax() / 1_048_576);
        jvm.put("threads", Thread.activeCount());
        jvm.put("uptimeMs", ManagementFactory.getRuntimeMXBean().getUptime());

        Map<String, Object> db = new LinkedHashMap<>();
        db.put("users", count("SELECT COUNT(*) FROM users"));
        db.put("activeUsers", count("SELECT COUNT(*) FROM users WHERE is_active"));
        db.put("products", count("SELECT COUNT(*) FROM products"));
        db.put("activeSessions", count("SELECT COUNT(*) FROM refresh_tokens WHERE NOT revoked AND expires_at > NOW()"));
        db.put("lockedAccounts", count("SELECT COUNT(*) FROM users WHERE locked_until > NOW()"));
        db.put("auditEntries", count("SELECT COUNT(*) FROM audit_logs"));
        return ResponseEntity.ok(Map.of("jvm", jvm, "database", db));
    }

    @GetMapping("/users/search")
    @Operation(summary = "Search users", description = "Matches username prefix or exact email (case-insensitive).")
    public ResponseEntity<PageResponse<UserResponse>> searchUsers(@RequestParam(required = false) String q,
                                                                  @RequestParam(defaultValue = "0") int page,
                                                                  @RequestParam(defaultValue = "20") int size) {
        var result = userUseCase.searchUsers(q, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50),
            Sort.by("username")));
        return ResponseEntity.ok(PageResponse.from(result, userWebMapper::toResponse));
    }

    @PostMapping("/users/{id}/force-logout")
    @Operation(summary = "Revoke every session of a user", description = "Incident response for a compromised account.")
    public ResponseEntity<Map<String, Object>> forceLogout(@PathVariable UUID id) {
        User user = userUseCase.getUserById(id);
        authUseCase.logoutAllDevices(user.getUsername());
        return ResponseEntity.ok(Map.of("userId", id, "action", "FORCE_LOGOUT"));
    }

    @GetMapping("/audit")
    @Operation(summary = "Audit log", description = "Filter by entityType, action and/or performedBy; newest first.")
    public ResponseEntity<Map<String, Object>> audit(@RequestParam(required = false) String entityType,
                                                     @RequestParam(required = false) String action,
                                                     @RequestParam(required = false) UUID performedBy,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "50") int size) {
        size = Math.min(Math.max(size, 1), 200);
        page = Math.max(page, 0);
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (entityType != null) { where.append(" AND entity_type = ?"); args.add(entityType); }
        if (action != null)     { where.append(" AND action = ?");      args.add(action); }
        if (performedBy != null){ where.append(" AND performed_by = ?"); args.add(performedBy); }

        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add(page * size);
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT id, entity_type, entity_id, action, performed_by, performed_at, ip_address, request_id "
                + "FROM audit_logs" + where + " ORDER BY performed_at DESC LIMIT ? OFFSET ?", pageArgs.toArray());

        long t = total == null ? 0 : total;
        return ResponseEntity.ok(Map.of("content", rows, "page", page, "size", size,
            "totalElements", t, "totalPages", (int) Math.ceil((double) t / size)));
    }

    @GetMapping("/audit/{entityType}/{entityId}")
    @Operation(summary = "Full change history of one entity", description = "Includes before/after snapshots.")
    public ResponseEntity<List<Map<String, Object>>> history(@PathVariable String entityType, @PathVariable String entityId) {
        return ResponseEntity.ok(jdbc.queryForList(
            "SELECT id, action, old_value::text AS old_value, new_value::text AS new_value, performed_by, performed_at "
                + "FROM audit_logs WHERE entity_type = ? AND entity_id = ? ORDER BY performed_at", entityType, entityId));
    }

    private long count(String sql) {
        Long n = jdbc.queryForObject(sql, Long.class);
        return n == null ? 0 : n;
    }
}
