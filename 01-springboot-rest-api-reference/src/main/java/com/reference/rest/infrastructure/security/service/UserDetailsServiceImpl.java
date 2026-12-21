package com.reference.rest.infrastructure.security.service;

import com.reference.rest.infrastructure.adapter.out.persistence.entity.UserEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.UserJpaRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads users from PostgreSQL for both password login (DaoAuthenticationProvider)
 * and bearer-token requests (JwtAuthenticationFilter). Accepts username or email.
 * Disabled and locked flags are passed to Spring Security, which then raises
 * DisabledException / LockedException during authentication.
 */
@Service
// noRollbackFor: this joins AuthService.login()'s transaction; an unknown user must not mark that one rollback-only
@Transactional(readOnly = true, noRollbackFor = UsernameNotFoundException.class)
public class UserDetailsServiceImpl implements UserDetailsService {

    private final UserJpaRepository userJpaRepository;

    public UserDetailsServiceImpl(UserJpaRepository userJpaRepository) {
        this.userJpaRepository = userJpaRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String usernameOrEmail) {
        UserEntity user = userJpaRepository.findByUsername(usernameOrEmail)
            .or(() -> userJpaRepository.findByEmail(usernameOrEmail.toLowerCase()))
            .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        return User.builder()
            .username(user.getUsername())
            .password(user.getPasswordHash())
            .authorities(user.getRoles().stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role.getName()))
                .toList())
            .disabled(!user.isActive())
            .accountLocked(user.isAccountLocked())
            .build();
    }
}
