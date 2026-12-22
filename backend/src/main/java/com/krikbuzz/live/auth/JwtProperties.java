package com.krikbuzz.live.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "krikbuzz.jwt")
public record JwtProperties(
        String secret,
        long expirationSeconds
) {
    public JwtProperties {
        if (expirationSeconds <= 0) {
            expirationSeconds = 86400;
        }
    }
}
