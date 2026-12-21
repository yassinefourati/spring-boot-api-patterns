package com.reference.rest.infrastructure.security;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Ownership checks for method security, e.g.
 * {@code @PreAuthorize("hasRole('ADMIN') or @userSecurity.isSelf(#id)")}.
 */
@Component("userSecurity")
public class UserSecurity {

    private final CurrentUser currentUser;

    public UserSecurity(CurrentUser currentUser) {
        this.currentUser = currentUser;
    }

    public boolean isSelf(UUID id) {
        return id != null && currentUser.id().map(id::equals).orElse(false);
    }
}
