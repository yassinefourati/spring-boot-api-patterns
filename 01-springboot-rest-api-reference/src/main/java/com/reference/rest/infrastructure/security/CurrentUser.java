package com.reference.rest.infrastructure.security;

import com.reference.rest.domain.exception.BusinessException;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.UserJpaRepository;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Resolves the authenticated caller to their database id (used for audit columns). */
@Component("currentUser")
public class CurrentUser {

    private final UserJpaRepository userRepo;

    public CurrentUser(UserJpaRepository userRepo) {
        this.userRepo = userRepo;
    }

    public Optional<String> username() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return Optional.of(auth.getName());
    }

    public Optional<UUID> id() {
        return username().flatMap(userRepo::findByUsername).map(u -> u.getId());
    }

    public UUID requireId() {
        return id().orElseThrow(() -> new BusinessException("UNAUTHENTICATED", "No authenticated user"));
    }
}
