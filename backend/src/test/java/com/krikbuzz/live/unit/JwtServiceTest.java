package com.krikbuzz.live.unit;

import com.krikbuzz.live.auth.AuthenticatedUser;
import com.krikbuzz.live.auth.JwtService;
import com.krikbuzz.live.auth.Role;
import com.krikbuzz.live.auth.User;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String VALID_SECRET = "unit-test-secret-key-with-at-least-32-bytes!";
    private static final String OTHER_SECRET = "different-secret-key-with-at-least-32-bytes!";

    @Test
    void rejectsMissingOrShortSecret() {
        assertThatThrownBy(() -> new JwtService(null, 3600, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService("   ", 3600, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtService("too-short-secret-31-bytes-12345", 3600, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void twoInstancesWithSameSecretAcceptEachOthersTokens() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-22T10:00:00Z"), ZoneOffset.UTC);
        JwtService instanceA = new JwtService(VALID_SECRET, 3600, clock);
        JwtService instanceB = new JwtService(VALID_SECRET, 3600, clock);

        User user = new User(UUID.randomUUID(), "fan@example.com", "hash", "Fan One", Role.FAN, clock.instant());
        String token = instanceA.generateToken(user);

        Optional<AuthenticatedUser> parsed = instanceB.parseToken(token);
        assertThat(parsed).isPresent();
        assertThat(parsed.get().id()).isEqualTo(user.getId());
        assertThat(parsed.get().email()).isEqualTo("fan@example.com");
        assertThat(parsed.get().name()).isEqualTo("Fan One");
        assertThat(parsed.get().role()).isEqualTo(Role.FAN);
    }

    @Test
    void rejectsMalformedTamperedWrongSecretAndExpiredTokens() {
        Instant issued = Instant.parse("2026-12-22T10:00:00Z");
        JwtService issuer = new JwtService(VALID_SECRET, 60, Clock.fixed(issued, ZoneOffset.UTC));
        JwtService otherSecretService = new JwtService(OTHER_SECRET, 60, Clock.fixed(issued, ZoneOffset.UTC));
        JwtService expiredClockService = new JwtService(VALID_SECRET, 60, Clock.fixed(issued.plusSeconds(120), ZoneOffset.UTC));

        User user = new User(UUID.randomUUID(), "fan@example.com", "hash", "Fan One", Role.FAN, issued);
        String token = issuer.generateToken(user);
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("aa") ? "bb" : "aa");

        assertThat(issuer.parseToken("not-a-jwt")).isEmpty();
        assertThat(issuer.parseToken(tampered)).isEmpty();
        assertThat(otherSecretService.parseToken(token)).isEmpty();
        assertThat(expiredClockService.parseToken(token)).isEmpty();
    }
}
