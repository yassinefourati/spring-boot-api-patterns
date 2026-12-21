package com.reference.rest.application.port.in;

import com.reference.rest.infrastructure.adapter.in.web.dto.request.LoginRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.request.RefreshTokenRequest;
import com.reference.rest.infrastructure.adapter.in.web.dto.response.AuthResponse;

public interface AuthUseCase {
    AuthResponse login(LoginRequest request, String clientIp);
    AuthResponse refreshToken(RefreshTokenRequest request);
    void logout(String refreshToken);
    void logoutAllDevices(String username);
    void changePassword(String username, String currentPassword, String newPassword);
    void forgotPassword(String email, String clientIp);
    void resetPassword(String token, String newPassword);
    void sendVerificationEmail(String username);
    void verifyEmail(String token);
}
