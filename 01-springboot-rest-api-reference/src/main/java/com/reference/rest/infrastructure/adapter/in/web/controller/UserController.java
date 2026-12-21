package com.reference.rest.infrastructure.adapter.in.web.controller;

import com.reference.rest.application.port.in.AuthUseCase;
import com.reference.rest.application.port.in.UserUseCase;
import com.reference.rest.domain.exception.BusinessException;
import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ChangePasswordRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.CreateUserRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateUserRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.PageResponse;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.UserResponse;
import com.reference.rest.infrastructure.adapter.in.web.mapper.UserWebMapper;
import com.reference.rest.infrastructure.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Users", description = "User management: CRUD, activation, password change")
public class UserController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "username", "email", "lastLoginAt");

    private final UserUseCase userUseCase;
    private final AuthUseCase authUseCase;
    private final UserWebMapper mapper;
    private final CurrentUser currentUser;

    public UserController(UserUseCase userUseCase, AuthUseCase authUseCase, UserWebMapper mapper, CurrentUser currentUser) {
        this.userUseCase = userUseCase;
        this.authUseCase = authUseCase;
        this.mapper = mapper;
        this.currentUser = currentUser;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Create user (admin)", description = "Creates a USER-role account. Returns 201 with Location.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Created"),
        @ApiResponse(responseCode = "400", description = "Validation failed"),
        @ApiResponse(responseCode = "409", description = "Username or email already exists")
    })
    public ResponseEntity<UserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        User user = userUseCase.createUser(request);
        return ResponseEntity.created(URI.create("/api/v1/users/" + user.getId())).body(mapper.toResponse(user));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List users (admin)", description = "Paginated; sortBy one of createdAt, username, email, lastLoginAt.")
    public ResponseEntity<PageResponse<UserResponse>> list(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(defaultValue = "createdAt") String sortBy,
        @RequestParam(defaultValue = "desc") String sortDir) {
        if (!SORTABLE.contains(sortBy)) {
            throw new BusinessException("INVALID_SORT", "sortBy must be one of " + SORTABLE);
        }
        Sort sort = Sort.by("asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC, sortBy);
        var users = userUseCase.getUsers(PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50), sort));
        return ResponseEntity.ok(PageResponse.from(users, mapper::toResponse));
    }

    @GetMapping("/me")
    @Operation(summary = "Current user's profile")
    public ResponseEntity<UserResponse> me(@AuthenticationPrincipal UserDetails principal) {
        return ResponseEntity.ok(mapper.toResponse(userUseCase.getUserByUsername(principal.getUsername())));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or @userSecurity.isSelf(#id)")
    @Operation(summary = "Get user", description = "Admins can read any user; other users only themselves.")
    public ResponseEntity<UserResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(mapper.toResponse(userUseCase.getUserById(id)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or @userSecurity.isSelf(#id)")
    @Operation(summary = "Update profile", description = "Updates the supplied profile fields.")
    public ResponseEntity<UserResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        return ResponseEntity.ok(mapper.toResponse(userUseCase.updateUser(id, request, currentUser.requireId())));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN') or @userSecurity.isSelf(#id)")
    @Operation(summary = "Partially update profile", description = "Only non-null fields are changed.")
    public ResponseEntity<UserResponse> patch(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
        return ResponseEntity.ok(mapper.toResponse(userUseCase.updateUser(id, request, currentUser.requireId())));
    }

    @PatchMapping("/me/password")
    @Operation(summary = "Change own password",
        description = "Requires the current password. Revokes all sessions and sends a notification email.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Password changed"),
        @ApiResponse(responseCode = "400", description = "Password policy not met"),
        @ApiResponse(responseCode = "422", description = "Current password wrong, or confirmation mismatch")
    })
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                               @AuthenticationPrincipal UserDetails principal) {
        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new BusinessException("PASSWORD_MISMATCH", "New password and confirmation do not match");
        }
        authUseCase.changePassword(principal.getUsername(), request.getCurrentPassword(), request.getNewPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/activate")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Activate account (admin)")
    public ResponseEntity<Map<String, Object>> activate(@PathVariable UUID id) {
        userUseCase.activateUser(id);
        return ResponseEntity.ok(Map.of("id", id, "status", "ACTIVE"));
    }

    @PostMapping("/{id}/deactivate")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Deactivate account (admin)", description = "Admin accounts cannot be deactivated.")
    public ResponseEntity<Map<String, Object>> deactivate(@PathVariable UUID id) {
        userUseCase.deactivateUser(id);
        return ResponseEntity.ok(Map.of("id", id, "status", "INACTIVE"));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Delete user (admin)", description = "Admin accounts cannot be deleted.")
    public ResponseEntity<Void> delete(@PathVariable UUID id) {
        userUseCase.deleteUser(id);
        return ResponseEntity.noContent().build();
    }
}
