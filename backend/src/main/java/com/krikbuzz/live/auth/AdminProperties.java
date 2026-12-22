package com.krikbuzz.live.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "krikbuzz.admin")
public record AdminProperties(
        String email,
        String password,
        String name
) {
    public AdminProperties {
        if (name == null || name.isBlank()) {
            name = "Krikbuzz Admin";
        }
    }

    @Override
    public String toString() {
        return "AdminProperties{email='" + email + "', name='" + name + "', password=[REDACTED]}";
    }
}
