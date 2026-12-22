package com.krikbuzz.live.auth;

import com.krikbuzz.live.auth.AuthDtos.AuthResponse;
import com.krikbuzz.live.auth.AuthDtos.LoginRequest;
import com.krikbuzz.live.auth.AuthDtos.SignupRequest;
import com.krikbuzz.live.auth.AuthDtos.UserDto;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    static final String INVALID_CREDENTIALS_MESSAGE = "Invalid email or password";
    static final String EMAIL_EXISTS_MESSAGE = "An account with this email already exists";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final String dummyHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("krikbuzz-timing-guard-" + UUID.randomUUID());
    }

    @Transactional
    public AuthResponse signup(SignupRequest request) {
        String passwordError = PasswordPolicy.validate(request.password());
        if (passwordError != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, passwordError);
        }

        String normalizedEmail = EmailNormalizer.normalize(request.email());
        String trimmedName = request.name().trim();
        if (trimmedName.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is required");
        }

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, EMAIL_EXISTS_MESSAGE);
        }

        User user = new User(
                UUID.randomUUID(),
                normalizedEmail,
                passwordEncoder.encode(request.password()),
                trimmedName,
                Role.FAN,
                Instant.now()
        );

        try {
            User saved = userRepository.saveAndFlush(user);
            String token = jwtService.generateToken(saved);
            return new AuthResponse(token, UserDto.from(saved));
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, EMAIL_EXISTS_MESSAGE);
        }
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String normalizedEmail = EmailNormalizer.normalize(request.email());
        Optional<User> found = userRepository.findByEmailIgnoreCase(normalizedEmail);
        if (found.isEmpty()) {
            passwordEncoder.matches(request.password(), dummyHash);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS_MESSAGE);
        }

        User user = found.get();
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, INVALID_CREDENTIALS_MESSAGE);
        }

        String token = jwtService.generateToken(user);
        return new AuthResponse(token, UserDto.from(user));
    }
}
