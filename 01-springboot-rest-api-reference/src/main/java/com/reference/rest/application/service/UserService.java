package com.reference.rest.application.service;

import com.reference.rest.application.port.in.UserUseCase;
import com.reference.rest.application.port.out.AuditLogPort;
import com.reference.rest.application.port.out.UserRepository;
import com.reference.rest.domain.exception.*;
import com.reference.rest.domain.model.Role;
import com.reference.rest.domain.model.User;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.CreateUserRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.UpdateUserRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class UserService implements UserUseCase {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogPort auditLogPort;

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       AuditLogPort auditLogPort) {
        this.userRepository  = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogPort    = auditLogPort;
    }

    @Override
    @Transactional
    public User createUser(CreateUserRequest request) {
        if (userRepository.existsByUsername(request.getUsername()))
            throw new DuplicateResourceException("User", "username", request.getUsername());
        if (userRepository.existsByEmail(request.getEmail()))
            throw new DuplicateResourceException("User", "email", request.getEmail());

        User user = User.builder()
            .username(request.getUsername())
            .email(request.getEmail().toLowerCase())
            .passwordHash(passwordEncoder.encode(request.getPassword()))
            .firstName(request.getFirstName())
            .lastName(request.getLastName())
            .phone(request.getPhone())
            .active(true)
            .verified(false)
            .roles(Set.of(Role.builder().name("USER").build()))
            .createdAt(Instant.now())
            .updatedAt(Instant.now())
            .build();

        User saved = userRepository.save(user);
        auditLogPort.log("User", saved.getId().toString(), "CREATE", null, saved, null, null, null);
        log.info("User created: {} ({})", saved.getId(), saved.getUsername());
        return saved;
    }

    @Override
    public User getUserById(UUID id) {
        return userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User", id));
    }

    @Override
    public User getUserByUsername(String username) {
        return userRepository.findByUsername(username)
            .orElseThrow(() -> new ResourceNotFoundException("User", "username", username));
    }

    @Override
    public Page<User> getUsers(Pageable pageable) {
        return userRepository.findAll(pageable);
    }

    @Override
    public Page<User> searchUsers(String query, Pageable pageable) {
        String q = (query == null || query.isBlank()) ? null : query.trim();
        return userRepository.search(q, pageable);
    }

    @Override
    @Transactional
    public User updateUser(UUID id, UpdateUserRequest request, UUID updatedBy) {
        User existing = getUserById(id);

        // Check email uniqueness only if email is changing
        if (request.getEmail() != null && !request.getEmail().equalsIgnoreCase(existing.getEmail())) {
            if (userRepository.existsByEmail(request.getEmail()))
                throw new DuplicateResourceException("User", "email", request.getEmail());
        }

        User updated = existing.toBuilder()
            .firstName (request.getFirstName()  != null ? request.getFirstName()  : existing.getFirstName())
            .lastName  (request.getLastName()   != null ? request.getLastName()   : existing.getLastName())
            .email     (request.getEmail()      != null ? request.getEmail().toLowerCase() : existing.getEmail())
            .phone     (request.getPhone()      != null ? request.getPhone()      : existing.getPhone())
            .updatedAt (Instant.now())
            .updatedBy (updatedBy)
            .build();

        User saved = userRepository.save(updated);
        auditLogPort.log("User", id.toString(), "UPDATE", existing, saved, updatedBy, null, null);
        return saved;
    }

    @Override
    @Transactional
    public void deleteUser(UUID id) {
        User user = getUserById(id);
        if (user.hasRole("ADMIN"))
            throw new InvalidOperationException("deleteUser", "Cannot delete an admin account");
        userRepository.deleteById(id);
        auditLogPort.log("User", id.toString(), "DELETE", user, null, null, null, null);
        log.info("User deleted: {}", id);
    }

    @Override
    @Transactional
    public void activateUser(UUID id) {
        User user = getUserById(id);
        if (user.isActive())
            throw new InvalidOperationException("activateUser", "User is already active");
        User activated = user.toBuilder().active(true).updatedAt(Instant.now()).build();
        userRepository.save(activated);
        auditLogPort.log("User", id.toString(), "ACTIVATE", user, activated, null, null, null);
    }

    @Override
    @Transactional
    public void deactivateUser(UUID id) {
        User user = getUserById(id);
        if (!user.isActive())
            throw new InvalidOperationException("deactivateUser", "User is already inactive");
        if (user.hasRole("ADMIN"))
            throw new InvalidOperationException("deactivateUser", "Cannot deactivate an admin account");
        User deactivated = user.toBuilder().active(false).updatedAt(Instant.now()).build();
        userRepository.save(deactivated);
        auditLogPort.log("User", id.toString(), "DEACTIVATE", user, deactivated, null, null, null);
    }
}
