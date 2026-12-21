package com.reference.rest.application.service;

import com.reference.rest.application.port.in.AuthUseCase;
import com.reference.rest.application.port.out.EmailPort;
import com.reference.rest.domain.exception.BusinessException;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.LoginRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.RefreshTokenRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.AuthResponse;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.UserResponse;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.EmailVerificationTokenEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.PasswordResetTokenEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.RefreshTokenEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.RoleEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.entity.UserEntity;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.EmailVerificationTokenJpaRepository;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.PasswordResetTokenJpaRepository;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.RefreshTokenJpaRepository;
import com.reference.rest.infrastructure.adapter.out.persistence.repository.UserJpaRepository;
import com.reference.rest.infrastructure.security.util.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Authentication lifecycle:
 * login (with brute-force lockout) · refresh-token rotation with reuse detection ·
 * logout / logout-all · change password · forgot/reset password · email verification.
 */
@Service
@Transactional
public class AuthService implements AuthUseCase {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final int MAX_SESSIONS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthenticationManager authManager;
    private final UserJpaRepository userRepo;
    private final RefreshTokenJpaRepository refreshTokenRepo;
    private final EmailVerificationTokenJpaRepository emailTokenRepo;
    private final PasswordResetTokenJpaRepository resetTokenRepo;
    private final JwtUtil jwtUtil;
    private final PasswordEncoder passwordEncoder;
    private final EmailPort emailPort;

    @Value("${app.jwt.refresh-expiration-ms:604800000}") private long refreshExpirationMs;
    @Value("${app.base-url:http://localhost:8081}")       private String baseUrl;
    @Value("${app.email-verification.expiry-hours:24}")   private int emailVerificationExpiryHours;
    @Value("${app.password-reset.expiry-minutes:30}")     private int passwordResetExpiryMinutes;
    @Value("${app.security.max-failed-logins:5}")         private int maxFailedLogins = 5;
    @Value("${app.security.lockout-minutes:15}")          private int lockoutMinutes = 15;

    public AuthService(AuthenticationManager authManager, UserJpaRepository userRepo,
                       RefreshTokenJpaRepository refreshTokenRepo,
                       EmailVerificationTokenJpaRepository emailTokenRepo,
                       PasswordResetTokenJpaRepository resetTokenRepo,
                       JwtUtil jwtUtil, PasswordEncoder passwordEncoder, EmailPort emailPort) {
        this.authManager = authManager;
        this.userRepo = userRepo;
        this.refreshTokenRepo = refreshTokenRepo;
        this.emailTokenRepo = emailTokenRepo;
        this.resetTokenRepo = resetTokenRepo;
        this.jwtUtil = jwtUtil;
        this.passwordEncoder = passwordEncoder;
        this.emailPort = emailPort;
    }

    // ── Login ────────────────────────────────────────────────────────────────

    @Override
    @Transactional(noRollbackFor = {BadCredentialsException.class, LockedException.class, DisabledException.class})
    public AuthResponse login(LoginRequest request, String clientIp) {
        try {
            authManager.authenticate(new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        } catch (BadCredentialsException e) {
            recordFailedLogin(request.username());
            throw new BadCredentialsException("Invalid username or password");
        }

        UserEntity user = findByUsernameOrEmail(request.username())
            .orElseThrow(() -> new BadCredentialsException("Invalid username or password"));

        userRepo.resetLoginAttempts(user.getId());
        userRepo.updateLastLogin(user.getId(), Instant.now(), clientIp);

        long active = refreshTokenRepo.countActiveTokensForUser(user.getId(), Instant.now());
        if (active >= MAX_SESSIONS) {
            log.info("User {} reached {} sessions; revoking older sessions", user.getUsername(), active);
            refreshTokenRepo.revokeAllUserTokens(user.getId());
        }
        return issueTokenPair(user);
    }

    private void recordFailedLogin(String usernameOrEmail) {
        findByUsernameOrEmail(usernameOrEmail).ifPresent(user -> {
            userRepo.incrementLoginAttempts(user.getId());
            if (user.getLoginAttempts() + 1 >= maxFailedLogins) {
                userRepo.lockAccount(user.getId(), Instant.now().plus(Duration.ofMinutes(lockoutMinutes)));
                log.warn("Account {} locked for {} minutes after {} failed logins",
                    user.getUsername(), lockoutMinutes, maxFailedLogins);
            }
        });
    }

    // ── Refresh-token rotation ───────────────────────────────────────────────

    /** noRollbackFor: on reuse the revocation of all sessions must be committed although the call fails. */
    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResponse refreshToken(RefreshTokenRequest request) {
        RefreshTokenEntity stored = refreshTokenRepo.findByToken(fingerprint(request.refreshToken()))
            .orElseThrow(() -> new BusinessException("TOKEN_NOT_FOUND", "Refresh token not recognised. Please log in again."));

        if (stored.isRevoked()) {
            log.warn("SECURITY: revoked refresh token reused for user {}; revoking all sessions",
                stored.getUser().getUsername());
            refreshTokenRepo.revokeAllUserTokens(stored.getUser().getId());
            throw new BusinessException("TOKEN_REUSE",
                "Refresh token was already used. All sessions have been revoked; please log in again.");
        }
        if (stored.isExpired()) {
            throw new BusinessException("TOKEN_EXPIRED", "Refresh token has expired. Please log in again.");
        }
        if (!stored.getUser().isActive() || stored.getUser().isAccountLocked()) {
            throw new BusinessException("ACCOUNT_UNAVAILABLE", "Account is disabled or locked.");
        }

        stored.setRevoked(true);
        refreshTokenRepo.save(stored);
        return issueTokenPair(stored.getUser());
    }

    // ── Logout ───────────────────────────────────────────────────────────────

    @Override
    public void logout(String refreshToken) {
        refreshTokenRepo.findByToken(fingerprint(refreshToken)).ifPresent(t -> {
            t.setRevoked(true);
            refreshTokenRepo.save(t);
        });
    }

    @Override
    public void logoutAllDevices(String username) {
        UserEntity user = userRepo.findByUsername(username)
            .orElseThrow(() -> new BusinessException("USER_NOT_FOUND", "User not found"));
        refreshTokenRepo.revokeAllUserTokens(user.getId());
        log.info("All sessions revoked for {}", username);
    }

    // ── Password change ──────────────────────────────────────────────────────

    @Override
    public void changePassword(String username, String currentPassword, String newPassword) {
        UserEntity user = userRepo.findByUsername(username)
            .orElseThrow(() -> new BusinessException("USER_NOT_FOUND", "User not found"));
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessException("WRONG_PASSWORD", "Current password is incorrect");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessException("PASSWORD_REUSE", "New password must differ from the current password");
        }
        userRepo.updatePassword(user.getId(), passwordEncoder.encode(newPassword));
        refreshTokenRepo.revokeAllUserTokens(user.getId());
        emailPort.sendPasswordChangedNotification(user.getEmail(), user.getUsername());
    }

    // ── Forgot / reset password ──────────────────────────────────────────────

    /** Always succeeds from the caller's view, so it cannot be used to discover registered emails. */
    @Override
    public void forgotPassword(String email, String clientIp) {
        userRepo.findByEmail(email.toLowerCase()).filter(UserEntity::isActive).ifPresent(user -> {
            resetTokenRepo.invalidateAllForUser(user.getId());
            String rawToken = secureToken();
            PasswordResetTokenEntity token = new PasswordResetTokenEntity();
            token.setUser(user);
            token.setToken(fingerprint(rawToken));
            token.setExpiresAt(Instant.now().plus(Duration.ofMinutes(passwordResetExpiryMinutes)));
            token.setIpAddress(clientIp);
            resetTokenRepo.save(token);
            emailPort.sendPasswordResetEmail(user.getEmail(), user.getUsername(),
                baseUrl + "/reset-password?token=" + rawToken);
        });
    }

    @Override
    public void resetPassword(String rawToken, String newPassword) {
        PasswordResetTokenEntity token = resetTokenRepo.findByToken(fingerprint(rawToken))
            .orElseThrow(() -> new BusinessException("TOKEN_INVALID", "Invalid or expired reset link. Request a new one."));
        if (token.isUsed()) {
            throw new BusinessException("TOKEN_INVALID", "This reset link has already been used.");
        }
        if (token.isExpired()) {
            throw new BusinessException("TOKEN_INVALID", "This reset link has expired. Request a new one.");
        }
        UserEntity user = token.getUser();
        userRepo.updatePassword(user.getId(), passwordEncoder.encode(newPassword));
        token.setUsed(true);
        resetTokenRepo.save(token);
        refreshTokenRepo.revokeAllUserTokens(user.getId());
        emailPort.sendPasswordChangedNotification(user.getEmail(), user.getUsername());
    }

    // ── Email verification ───────────────────────────────────────────────────

    @Override
    public void sendVerificationEmail(String username) {
        UserEntity user = userRepo.findByUsername(username)
            .orElseThrow(() -> new BusinessException("USER_NOT_FOUND", "User not found"));
        if (user.isVerified()) {
            throw new BusinessException("ALREADY_VERIFIED", "Email address is already verified");
        }
        emailTokenRepo.invalidateAllForUser(user.getId());
        String rawToken = secureToken();
        EmailVerificationTokenEntity token = new EmailVerificationTokenEntity();
        token.setUser(user);
        token.setToken(fingerprint(rawToken));
        token.setExpiresAt(Instant.now().plus(Duration.ofHours(emailVerificationExpiryHours)));
        emailTokenRepo.save(token);
        emailPort.sendVerificationEmail(user.getEmail(), user.getUsername(),
            baseUrl + "/api/v1/auth/verify-email?token=" + rawToken);
    }

    @Override
    public void verifyEmail(String rawToken) {
        EmailVerificationTokenEntity token = emailTokenRepo.findByToken(fingerprint(rawToken))
            .orElseThrow(() -> new BusinessException("TOKEN_INVALID", "Invalid or expired verification link."));
        if (!token.isValid()) {
            throw new BusinessException("TOKEN_INVALID",
                token.isUsed() ? "Email has already been verified." : "Verification link has expired. Request a new one.");
        }
        userRepo.markEmailVerified(token.getUser().getId());
        token.setUsed(true);
        emailTokenRepo.save(token);
    }

    // ── Housekeeping ─────────────────────────────────────────────────────────

    @Scheduled(cron = "${app.security.token-cleanup-cron:0 0 3 * * *}")
    public void purgeExpiredTokens() {
        Instant now = Instant.now();
        int refresh = refreshTokenRepo.deleteExpiredAndRevoked(now);
        int email = emailTokenRepo.deleteExpired(now);
        int reset = resetTokenRepo.deleteExpired(now);
        log.info("Token purge removed {} refresh, {} verification, {} reset tokens", refresh, email, reset);
    }

    // ── Internals ────────────────────────────────────────────────────────────

    private java.util.Optional<UserEntity> findByUsernameOrEmail(String value) {
        return userRepo.findByUsername(value).or(() -> userRepo.findByEmail(value.toLowerCase()));
    }

    private AuthResponse issueTokenPair(UserEntity user) {
        User principal = new User(user.getUsername(), user.getPasswordHash(),
            user.getRoles().stream().map(r -> new SimpleGrantedAuthority("ROLE_" + r.getName())).toList());
        Map<String, Object> claims = Map.of(
            "roles", user.getRoles().stream().map(RoleEntity::getName).toList(),
            "email", user.getEmail());

        String accessToken = jwtUtil.generateAccessToken(principal, user.getId(), claims);
        String refreshToken = jwtUtil.generateRefreshToken(principal, user.getId());

        RefreshTokenEntity entity = new RefreshTokenEntity();
        entity.setUser(user);
        entity.setToken(fingerprint(refreshToken));   // only the hash is stored
        entity.setExpiresAt(Instant.now().plusMillis(refreshExpirationMs));
        refreshTokenRepo.save(entity);

        return AuthResponse.builder()
            .accessToken(accessToken)
            .refreshToken(refreshToken)
            .tokenType("Bearer")
            .expiresAt(jwtUtil.extractExpiration(accessToken))
            .user(UserResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .verified(user.isVerified())
                .roles(user.getRoles().stream().map(RoleEntity::getName).collect(Collectors.toSet()))
                .build())
            .build();
    }

    private static String secureToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Refresh, reset and verification tokens are stored as SHA-256 fingerprints, never in clear text:
     * a leaked database dump cannot be replayed as valid tokens.
     */
    public static String fingerprint(String token) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(d);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
