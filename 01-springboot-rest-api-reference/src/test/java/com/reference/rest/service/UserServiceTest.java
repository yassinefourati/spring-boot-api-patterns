package com.reference.rest.service;

import com.reference.rest.application.port.out.AuditLogPort;
import com.reference.rest.application.port.out.UserRepository;
import com.reference.rest.application.service.UserService;
import com.reference.rest.domain.exception.*;
import com.reference.rest.domain.model.Role;
import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.CreateUserRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateUserRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock UserRepository userRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock AuditLogPort auditLogPort;
    @InjectMocks UserService userService;

    private User existingUser;

    @BeforeEach
    void setUp() {
        existingUser = User.builder()
            .id(UUID.randomUUID())
            .username("alice")
            .email("alice@example.com")
            .passwordHash("hashed")
            .firstName("Alice").lastName("Smith")
            .active(true).verified(true)
            .roles(Set.of(Role.builder().name("USER").build()))
            .createdAt(Instant.now()).updatedAt(Instant.now())
            .build();
    }

    // ── CREATE ────────────────────────────────────────────────────────────────

    @Test
    void createUser_success() {
        CreateUserRequest req = new CreateUserRequest();
        req.setUsername("bob");
        req.setEmail("bob@example.com");
        req.setPassword("Pass@word1");

        when(userRepository.existsByUsername("bob")).thenReturn(false);
        when(userRepository.existsByEmail("bob@example.com")).thenReturn(false);
        when(passwordEncoder.encode("Pass@word1")).thenReturn("hashed-bob");
        when(userRepository.save(any())).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            return User.builder().id(UUID.randomUUID())
                .username(u.getUsername()).email(u.getEmail())
                .passwordHash(u.getPasswordHash())
                .active(true).verified(false)
                .roles(u.getRoles()).createdAt(Instant.now()).updatedAt(Instant.now()).build();
        });

        User created = userService.createUser(req);

        assertThat(created.getUsername()).isEqualTo("bob");
        assertThat(created.getEmail()).isEqualTo("bob@example.com");
        assertThat(created.getPasswordHash()).isEqualTo("hashed-bob");
        assertThat(created.isActive()).isTrue();
        assertThat(created.isVerified()).isFalse();
        verify(auditLogPort).log(eq("User"), any(), eq("CREATE"), isNull(), any(), any(), any(), any());
    }

    @Test
    void createUser_duplicate_username_throws() {
        CreateUserRequest req = new CreateUserRequest();
        req.setUsername("alice");
        req.setEmail("other@example.com");
        req.setPassword("Pass@word1");

        when(userRepository.existsByUsername("alice")).thenReturn(true);

        assertThatThrownBy(() -> userService.createUser(req))
            .isInstanceOf(DuplicateResourceException.class)
            .hasMessageContaining("username")
            .hasMessageContaining("alice");

        verify(userRepository, never()).save(any());
    }

    @Test
    void createUser_duplicate_email_throws() {
        CreateUserRequest req = new CreateUserRequest();
        req.setUsername("newuser");
        req.setEmail("alice@example.com");
        req.setPassword("Pass@word1");

        when(userRepository.existsByUsername("newuser")).thenReturn(false);
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.createUser(req))
            .isInstanceOf(DuplicateResourceException.class)
            .hasMessageContaining("email");
    }

    // ── READ ──────────────────────────────────────────────────────────────────

    @Test
    void getUserById_found() {
        when(userRepository.findById(existingUser.getId())).thenReturn(Optional.of(existingUser));
        assertThat(userService.getUserById(existingUser.getId())).isEqualTo(existingUser);
    }

    @Test
    void getUserById_not_found_throws() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getUserById(id))
            .isInstanceOf(ResourceNotFoundException.class)
            .hasMessageContaining("User");
    }

    // ── UPDATE ────────────────────────────────────────────────────────────────

    @Test
    void updateUser_email_to_existing_throws() {
        UpdateUserRequest req = new UpdateUserRequest();
        req.setEmail("bob@example.com");

        when(userRepository.findById(existingUser.getId())).thenReturn(Optional.of(existingUser));
        when(userRepository.existsByEmail("bob@example.com")).thenReturn(true);

        assertThatThrownBy(() -> userService.updateUser(existingUser.getId(), req, UUID.randomUUID()))
            .isInstanceOf(DuplicateResourceException.class)
            .hasMessageContaining("email");
    }

    @Test
    void updateUser_same_email_not_duplicate_checked() {
        UpdateUserRequest req = new UpdateUserRequest();
        req.setEmail("alice@example.com"); // same email

        when(userRepository.findById(existingUser.getId())).thenReturn(Optional.of(existingUser));
        when(userRepository.save(any())).thenReturn(existingUser);

        // Should NOT call existsByEmail for same email
        userService.updateUser(existingUser.getId(), req, UUID.randomUUID());

        verify(userRepository, never()).existsByEmail(any());
    }

    // ── ACTIVATION ────────────────────────────────────────────────────────────

    @Test
    void activateUser_already_active_throws() {
        when(userRepository.findById(existingUser.getId())).thenReturn(Optional.of(existingUser));

        assertThatThrownBy(() -> userService.activateUser(existingUser.getId()))
            .isInstanceOf(InvalidOperationException.class)
            .hasMessageContaining("already active");
    }

    @Test
    void deactivateUser_admin_throws() {
        User admin = existingUser.toBuilder()
            .roles(Set.of(Role.builder().name("ADMIN").build())).build();

        when(userRepository.findById(admin.getId())).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> userService.deactivateUser(admin.getId()))
            .isInstanceOf(InvalidOperationException.class)
            .hasMessageContaining("admin");
    }

    // ── DELETE ────────────────────────────────────────────────────────────────

    @Test
    void deleteUser_admin_throws() {
        User admin = existingUser.toBuilder()
            .roles(Set.of(Role.builder().name("ADMIN").build())).build();

        when(userRepository.findById(admin.getId())).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> userService.deleteUser(admin.getId()))
            .isInstanceOf(InvalidOperationException.class)
            .hasMessageContaining("Cannot delete an admin");

        verify(userRepository, never()).deleteById(any());
    }

    @Test
    void deleteUser_normal_user_succeeds() {
        when(userRepository.findById(existingUser.getId())).thenReturn(Optional.of(existingUser));

        userService.deleteUser(existingUser.getId());

        verify(userRepository).deleteById(existingUser.getId());
        verify(auditLogPort).log(eq("User"), any(), eq("DELETE"), any(), isNull(), any(), any(), any());
    }
}
