package com.reference.rest.domain.model;

import lombok.Builder;
import lombok.Getter;
import lombok.With;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * User domain model - pure domain object, no framework dependencies.
 * Follows DDD principles: rich domain model with business logic.
 */
@Getter
@Builder(toBuilder = true)
@With
public class User implements java.io.Serializable {

    private final UUID id;
    private final String username;
    private final String email;
    private final String passwordHash;
    private final String firstName;
    private final String lastName;
    private final String phone;
    private final boolean active;
    private final boolean verified;
    private final Set<Role> roles;
    private final Instant lastLoginAt;
    private final Instant createdAt;
    private final Instant updatedAt;
    private final UUID createdBy;
    private final UUID updatedBy;
    private final long version;

    public String getFullName() {
        if (firstName == null && lastName == null) return username;
        if (firstName == null) return lastName;
        if (lastName == null) return firstName;
        return firstName + " " + lastName;
    }

    public boolean hasRole(String roleName) {
        return roles != null && roles.stream()
                .anyMatch(r -> r.getName().equals(roleName));
    }

    public boolean isAdmin() {
        return hasRole("ADMIN");
    }
}
