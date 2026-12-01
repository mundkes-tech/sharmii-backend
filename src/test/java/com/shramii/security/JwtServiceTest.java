package com.shramii.security;

import com.shramii.config.JwtProperties;
import com.shramii.entity.Role;
import com.shramii.entity.User;
import com.shramii.exception.InvalidTokenException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String TEST_SECRET = "test-secret-key-that-is-at-least-32-characters-long";

    @Test
    void generateAndParseTokenRoundTrip() {
        JwtService jwtService = new JwtService(new JwtProperties(TEST_SECRET, 60_000));
        User user = createUser(42L, "alice@example.com", Role.CUSTOMER);

        String token = jwtService.generateToken(user);
        AuthenticatedUser parsed = jwtService.parseToken(token);

        assertThat(parsed.id()).isEqualTo(42L);
        assertThat(parsed.email()).isEqualTo("alice@example.com");
        assertThat(parsed.role()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void parseTokenThrowsOnExpiredToken() {
        JwtService jwtService = new JwtService(new JwtProperties(TEST_SECRET, -1_000));
        User user = createUser(7L, "bob@example.com", Role.AGENT);

        String expiredToken = jwtService.generateToken(user);

        assertThatThrownBy(() -> jwtService.parseToken(expiredToken))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void parseTokenThrowsOnTamperedToken() {
        JwtService jwtService = new JwtService(new JwtProperties(TEST_SECRET, 60_000));

        assertThatThrownBy(() -> jwtService.parseToken("not.a.valid.jwt"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("Invalid JWT");
    }

    private User createUser(Long id, String email, Role role) {
        User user = new User();
        user.setId(id);
        user.setName("Test User");
        user.setEmail(email);
        user.setPasswordHash("hashed");
        user.setRole(role);
        return user;
    }
}
