package com.reference.rest.auth;

import com.reference.rest.application.port.out.EmailPort;
import com.reference.rest.application.service.AuthService;
import com.reference.rest.domain.exception.BusinessException;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.LoginRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.RefreshTokenRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.AuthResponse;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.PasswordResetTokenEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.RefreshTokenEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.RoleEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.UserEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.*;
import com.reference.rest.infrastructure.security.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock AuthenticationManager authManager;
    @Mock UserJpaRepository userRepo;
    @Mock RefreshTokenJpaRepository refreshTokenRepo;
    @Mock EmailVerificationTokenJpaRepository emailTokenRepo;
    @Mock PasswordResetTokenJpaRepository resetTokenRepo;
    @Mock JwtUtil jwtUtil;
    @Mock PasswordEncoder passwordEncoder;
    @Mock EmailPort emailPort;
    @InjectMocks AuthService authService;

    private UserEntity alice;

    @BeforeEach
    void setUp() {
        RoleEntity role = RoleEntity.builder().id(UUID.randomUUID()).name("USER").build();
        alice = UserEntity.builder().id(UUID.randomUUID()).username("alice").email("alice@example.com")
            .passwordHash("hash").active(true).verified(true).roles(Set.of(role)).build();
    }

    private void stubTokenIssuing() {
        when(jwtUtil.generateAccessToken(any(), any(), any())).thenReturn("access");
        when(jwtUtil.generateRefreshToken(any(), any())).thenReturn("refresh");
        when(jwtUtil.extractExpiration("access")).thenReturn(Instant.now().plusSeconds(900));
    }

    @Test
    void login_success_issues_tokens_and_resets_failed_attempts() {
        when(userRepo.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(refreshTokenRepo.countActiveTokensForUser(eq(alice.getId()), any())).thenReturn(0L);
        stubTokenIssuing();

        AuthResponse r = authService.login(new LoginRequest("alice", "Alice@123!"), "127.0.0.1");

        assertThat(r.getAccessToken()).isEqualTo("access");
        assertThat(r.getRefreshToken()).isEqualTo("refresh");
        assertThat(r.getTokenType()).isEqualTo("Bearer");
        verify(userRepo).resetLoginAttempts(alice.getId());
        verify(userRepo).updateLastLogin(eq(alice.getId()), any(), eq("127.0.0.1"));
        verify(refreshTokenRepo).save(any(RefreshTokenEntity.class));
    }

    @Test
    void login_bad_credentials_counts_attempt_and_locks_at_threshold() {
        alice.setLoginAttempts(4);
        doThrow(new BadCredentialsException("bad")).when(authManager).authenticate(any());
        when(userRepo.findByUsername("alice")).thenReturn(Optional.of(alice));

        assertThatThrownBy(() -> authService.login(new LoginRequest("alice", "wrong"), "127.0.0.1"))
            .isInstanceOf(BadCredentialsException.class);

        verify(userRepo).incrementLoginAttempts(alice.getId());
        verify(userRepo).lockAccount(eq(alice.getId()), any());
        verify(refreshTokenRepo, never()).save(any());
    }

    @Test
    void refresh_rotates_token() {
        RefreshTokenEntity stored = new RefreshTokenEntity();
        stored.setToken("old");
        stored.setUser(alice);
        stored.setExpiresAt(Instant.now().plusSeconds(3600));
        when(refreshTokenRepo.findByToken(AuthService.fingerprint("old"))).thenReturn(Optional.of(stored));
        stubTokenIssuing();

        AuthResponse r = authService.refreshToken(new RefreshTokenRequest("old"));

        assertThat(r.getRefreshToken()).isEqualTo("refresh");
        assertThat(stored.isRevoked()).isTrue();
        verify(refreshTokenRepo, times(2)).save(any());
    }

    @Test
    void refresh_with_revoked_token_revokes_every_session() {
        RefreshTokenEntity stored = new RefreshTokenEntity();
        stored.setToken("stolen");
        stored.setUser(alice);
        stored.setRevoked(true);
        stored.setExpiresAt(Instant.now().plusSeconds(3600));
        when(refreshTokenRepo.findByToken(AuthService.fingerprint("stolen"))).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> authService.refreshToken(new RefreshTokenRequest("stolen")))
            .isInstanceOf(BusinessException.class)
            .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo("TOKEN_REUSE");
        verify(refreshTokenRepo).revokeAllUserTokens(alice.getId());
    }

    @Test
    void refresh_with_expired_token_fails() {
        RefreshTokenEntity stored = new RefreshTokenEntity();
        stored.setToken("expired");
        stored.setUser(alice);
        stored.setExpiresAt(Instant.now().minusSeconds(1));
        when(refreshTokenRepo.findByToken(AuthService.fingerprint("expired"))).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> authService.refreshToken(new RefreshTokenRequest("expired")))
            .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo("TOKEN_EXPIRED");
    }

    @Test
    void change_password_requires_current_password() {
        when(userRepo.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(passwordEncoder.matches("wrong", "hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.changePassword("alice", "wrong", "New@Pass123"))
            .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo("WRONG_PASSWORD");
        verify(userRepo, never()).updatePassword(any(), any());
    }

    @Test
    void change_password_updates_hash_and_revokes_sessions() {
        when(userRepo.findByUsername("alice")).thenReturn(Optional.of(alice));
        when(passwordEncoder.matches("Alice@123!", "hash")).thenReturn(true);
        when(passwordEncoder.matches("New@Pass123", "hash")).thenReturn(false);
        when(passwordEncoder.encode("New@Pass123")).thenReturn("newhash");

        authService.changePassword("alice", "Alice@123!", "New@Pass123");

        verify(userRepo).updatePassword(alice.getId(), "newhash");
        verify(refreshTokenRepo).revokeAllUserTokens(alice.getId());
        verify(emailPort).sendPasswordChangedNotification("alice@example.com", "alice");
    }

    @Test
    void forgot_password_sends_email_for_known_user() {
        when(userRepo.findByEmail("alice@example.com")).thenReturn(Optional.of(alice));

        authService.forgotPassword("alice@example.com", "127.0.0.1");

        verify(resetTokenRepo).invalidateAllForUser(alice.getId());
        verify(resetTokenRepo).save(any(PasswordResetTokenEntity.class));
        verify(emailPort).sendPasswordResetEmail(eq("alice@example.com"), eq("alice"), anyString());
    }

    @Test
    void forgot_password_is_silent_for_unknown_email() {
        when(userRepo.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatNoException().isThrownBy(() -> authService.forgotPassword("nobody@example.com", "127.0.0.1"));
        verifyNoInteractions(emailPort);
    }

    @Test
    void reset_password_rejects_used_token() {
        PasswordResetTokenEntity t = new PasswordResetTokenEntity();
        t.setUser(alice);
        t.setUsed(true);
        t.setExpiresAt(Instant.now().plusSeconds(600));
        when(resetTokenRepo.findByToken(AuthService.fingerprint("t"))).thenReturn(Optional.of(t));

        assertThatThrownBy(() -> authService.resetPassword("t", "New@Pass123"))
            .isInstanceOf(BusinessException.class).hasMessageContaining("already been used");
    }
}
