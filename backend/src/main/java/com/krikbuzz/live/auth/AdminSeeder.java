package com.krikbuzz.live.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Component
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final AdminProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    public AdminSeeder(
            AdminProperties properties,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seed();
    }

    @Transactional
    public void seed() {
        String rawEmail = properties.email();
        String rawPassword = properties.password();
        if (rawEmail == null || rawEmail.isBlank() || rawPassword == null || rawPassword.isBlank()) {
            log.warn("Admin seeding skipped: ADMIN_EMAIL or ADMIN_PASSWORD is not configured");
            return;
        }

        String normalizedEmail = EmailNormalizer.normalize(rawEmail);
        String passwordError = PasswordPolicy.validate(rawPassword);
        if (passwordError != null) {
            log.error("Admin seeding failed for '{}': {}", normalizedEmail, passwordError);
            return;
        }

        // Atomic insert so concurrent multi-instance startups never fail or create duplicates.
        int inserted = jdbcTemplate.update(
                """
                INSERT INTO users (id, email, password_hash, name, role, created_at)
                VALUES (?, ?, ?, ?, 'ADMIN', NOW())
                ON CONFLICT DO NOTHING
                """,
                UUID.randomUUID(),
                normalizedEmail,
                passwordEncoder.encode(rawPassword),
                properties.name().trim()
        );

        if (inserted > 0) {
            log.info("Seeded admin account for '{}'", normalizedEmail);
            return;
        }

        Optional<User> existing = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (existing.isPresent() && existing.get().getRole() != Role.ADMIN) {
            log.error("Admin seeding aborted: email '{}' already belongs to a {} account and will not be promoted",
                    normalizedEmail, existing.get().getRole());
        }
    }
}
