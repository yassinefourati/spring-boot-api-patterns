package com.reference.rest.integration;

import com.reference.rest.infrastructure.adapter.in.web.dto.response.AuthResponse;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuthIntegrationTest extends BaseIntegrationTest {

    @Autowired TestRestTemplate restTemplate;

    static String accessToken;
    static String refreshToken;

    @Test @Order(1)
    void login_with_seeded_admin_returns_tokens() {
        Map<String, String> body = Map.of("username", "admin", "password", "Admin@123!");

        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
            "/api/v1/auth/login", body, AuthResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getAccessToken()).isNotBlank();
        assertThat(resp.getBody().getRefreshToken()).isNotBlank();
        assertThat(resp.getBody().getTokenType()).isEqualTo("Bearer");
        assertThat(resp.getBody().getExpiresAt()).isNotNull();

        accessToken  = resp.getBody().getAccessToken();
        refreshToken = resp.getBody().getRefreshToken();
    }

    @Test @Order(2)
    void login_wrong_password_returns_401() {
        Map<String, String> body = Map.of("username", "admin", "password", "wrongpassword");

        ResponseEntity<Map> resp = restTemplate.postForEntity(
            "/api/v1/auth/login", body, Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(resp.getBody()).containsKey("title");
        assertThat(resp.getBody().get("status")).isEqualTo(401);
    }

    @Test @Order(3)
    void refresh_token_returns_new_pair() {
        assertThat(refreshToken).isNotNull();

        Map<String, String> body = Map.of("refreshToken", refreshToken);
        ResponseEntity<AuthResponse> resp = restTemplate.postForEntity(
            "/api/v1/auth/refresh", body, AuthResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().getAccessToken()).isNotBlank();
        assertThat(resp.getBody().getRefreshToken()).isNotBlank();
        // Rotated — new refresh token different from original
        assertThat(resp.getBody().getRefreshToken()).isNotEqualTo(refreshToken);

        // Update for subsequent tests
        accessToken  = resp.getBody().getAccessToken();
        refreshToken = resp.getBody().getRefreshToken();
    }

    @Test @Order(4)
    void refresh_with_unknown_token_is_rejected() {
        Map<String, String> body = Map.of("refreshToken", "this-token-does-not-exist");

        ResponseEntity<Map> resp = restTemplate.postForEntity(
            "/api/v1/auth/refresh", body, Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test @Order(5)
    void refresh_token_is_not_accepted_as_access_token() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(refreshToken);

        ResponseEntity<Map> resp = restTemplate.exchange(
            "/api/v1/users/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test @Order(5)
    void protected_endpoint_with_valid_token_succeeds() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);

        ResponseEntity<Map> resp = restTemplate.exchange(
            "/api/v1/users/me", HttpMethod.GET,
            new HttpEntity<>(headers), Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test @Order(6)
    void protected_endpoint_without_token_returns_401() {
        ResponseEntity<Map> resp = restTemplate.getForEntity("/api/v1/users/me", Map.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test @Order(7)
    void forgot_password_always_returns_200() {
        // Known email
        ResponseEntity<Map> resp1 = restTemplate.postForEntity(
            "/api/v1/auth/forgot-password?email=admin@reference.com", null, Map.class);
        assertThat(resp1.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Unknown email — should still return 200 (anti-enumeration)
        ResponseEntity<Map> resp2 = restTemplate.postForEntity(
            "/api/v1/auth/forgot-password?email=unknown@nobody.com", null, Map.class);
        assertThat(resp2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp2.getBody().get("message").toString())
            .contains("If that email is registered");
    }

    @Test @Order(8)
    void logout_revokes_session() {
        Map<String, String> body = Map.of("refreshToken", refreshToken);

        ResponseEntity<Map> resp = restTemplate.postForEntity(
            "/api/v1/auth/logout", body, Map.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody().get("message").toString()).contains("Logged out");

        // Attempting to refresh revoked token should fail
        ResponseEntity<Map> refreshResp = restTemplate.postForEntity(
            "/api/v1/auth/refresh", body, Map.class);
        assertThat(refreshResp.getStatusCode()).isIn(
            HttpStatus.UNPROCESSABLE_CONTENT, HttpStatus.BAD_REQUEST);
    }

    @Test @Order(9)
    void login_is_rate_limited_per_client() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Forwarded-For", "203.0.113.9");   // separate bucket; trusted only because the test enables it
        HttpEntity<Map<String, String>> req = new HttpEntity<>(Map.of("username", "nobody", "password", "wrong"), h);

        HttpStatusCode last = null;
        for (int i = 0; i < 6; i++) {
            last = restTemplate.exchange("/api/v1/auth/login", HttpMethod.POST, req, Map.class).getStatusCode();
        }
        assertThat(last).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test @Order(10)
    void login_with_unknown_user_returns_401() {
        assertThat(loginFrom("203.0.113.10", "nobody", "wrong", Map.class).getStatusCode())
            .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test @Order(11)
    void reusing_a_rotated_refresh_token_revokes_every_session() {
        String first = loginFrom("203.0.113.11", "bob", "Bob@123!", AuthResponse.class).getBody().getRefreshToken();
        String second = restTemplate.postForEntity("/api/v1/auth/refresh",
            Map.of("refreshToken", first), AuthResponse.class).getBody().getRefreshToken();

        ResponseEntity<Map> reuse = restTemplate.postForEntity("/api/v1/auth/refresh", Map.of("refreshToken", first), Map.class);
        assertThat(reuse.getBody()).containsEntry("errorCode", "TOKEN_REUSE");

        ResponseEntity<Map> successor = restTemplate.postForEntity("/api/v1/auth/refresh", Map.of("refreshToken", second), Map.class);
        assertThat(successor.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    /** Each caller gets its own rate-limit bucket through X-Forwarded-For. */
    private <T> ResponseEntity<T> loginFrom(String ip, String username, String password, Class<T> type) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("X-Forwarded-For", ip);
        return restTemplate.exchange("/api/v1/auth/login", HttpMethod.POST,
            new HttpEntity<>(Map.of("username", username, "password", password), h), type);
    }
}
