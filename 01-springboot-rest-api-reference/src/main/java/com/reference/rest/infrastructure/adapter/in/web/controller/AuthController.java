package com.reference.rest.infrastructure.adapter.in.web.controller;

import com.reference.rest.application.port.in.AuthUseCase;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.LoginRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.RefreshTokenRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.ResetPasswordRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.AuthResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@Validated
@Tag(name = "Authentication", description = "JWT lifecycle, password reset, email verification")
public class AuthController {

    private final AuthUseCase authService;

    public AuthController(AuthUseCase authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    @Operation(summary = "Login", description = "Returns a 15-minute access token and a 7-day refresh token. "
        + "After 5 failed attempts the account is locked for 15 minutes; the endpoint is also rate limited to 5/min per client.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Authenticated"),
        @ApiResponse(responseCode = "401", description = "Invalid credentials, account disabled or locked"),
        @ApiResponse(responseCode = "429", description = "Rate limit exceeded")
    })
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return ResponseEntity.ok(authService.login(request, http.getRemoteAddr()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate refresh token", description = "Revokes the presented refresh token and issues a new pair. "
        + "Presenting an already-rotated token revokes every session for that user (theft detection).")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "New token pair"),
        @ApiResponse(responseCode = "422", description = "Token unknown, expired, or reused")
    })
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(authService.refreshToken(request));
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout this device", description = "Revokes the given refresh token. The access token expires on its own within 15 minutes.")
    public ResponseEntity<Map<String, String>> logout(@Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.ok(Map.of("message", "Logged out"));
    }

    @PostMapping("/logout-all")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Logout every device", description = "Revokes all refresh tokens of the authenticated user.")
    public ResponseEntity<Map<String, String>> logoutAll(@AuthenticationPrincipal UserDetails principal) {
        authService.logoutAllDevices(principal.getUsername());
        return ResponseEntity.ok(Map.of("message", "All sessions revoked"));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password reset email",
        description = "Always returns 200 so the endpoint cannot be used to discover registered emails. Link valid 30 minutes.")
    public ResponseEntity<Map<String, String>> forgotPassword(@RequestParam @Email @NotBlank String email,
                                                              HttpServletRequest http) {
        authService.forgotPassword(email, http.getRemoteAddr());
        return ResponseEntity.ok(Map.of("message", "If that email is registered, a reset link has been sent"));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset password with the emailed token",
        description = "Sets the new password, invalidates the token and revokes all sessions.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Password reset"),
        @ApiResponse(responseCode = "400", description = "Password policy not met"),
        @ApiResponse(responseCode = "422", description = "Token invalid, expired, or used")
    })
    public ResponseEntity<Map<String, String>> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.ok(Map.of("message", "Password reset. Please log in with your new password."));
    }

    @GetMapping("/verify-email")
    @Operation(summary = "Verify email address with the emailed token")
    public ResponseEntity<Map<String, String>> verifyEmail(@RequestParam @NotBlank String token) {
        authService.verifyEmail(token);
        return ResponseEntity.ok(Map.of("message", "Email address verified"));
    }

    @PostMapping("/resend-verification")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Resend the verification email to the authenticated user")
    public ResponseEntity<Map<String, String>> resendVerification(@AuthenticationPrincipal UserDetails principal) {
        authService.sendVerificationEmail(principal.getUsername());
        return ResponseEntity.ok(Map.of("message", "Verification email sent"));
    }
}
