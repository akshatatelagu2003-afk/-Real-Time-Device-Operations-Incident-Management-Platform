package com.deviceops.service;

import com.deviceops.dto.AuthDTOs;
import com.deviceops.exception.ApiException;
import com.deviceops.model.entity.User;
import com.deviceops.model.enums.UserRole;
import com.deviceops.repository.UserRepository;
import com.deviceops.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);

    public AuthService(UserRepository userRepository, JwtService jwtService) {
        this.userRepository = userRepository;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthDTOs.AuthResponse login(AuthDTOs.LoginRequest request) {
        User user = userRepository.findByUsernameIgnoreCase(request.username().trim())
            .orElseThrow(() -> ApiException.unauthorized("Invalid username or password"));

        if (!user.isActive()) {
            throw ApiException.unauthorized("User account is disabled");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            log.warn("Failed login attempt for username={}", request.username());
            throw ApiException.unauthorized("Invalid username or password");
        }

        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        JwtService.TokenResult token = jwtService.generateToken(user);
        log.info("User logged in: {} ({})", user.getUsername(), user.getRole());

        return new AuthDTOs.AuthResponse(
            token.token(),
            "Bearer",
            token.expiresAt(),
            toResponse(user)
        );
    }

    @Transactional
    public AuthDTOs.AuthResponse register(AuthDTOs.RegisterRequest request) {
        String username = request.username().trim();
        String email = request.email().trim().toLowerCase();

        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw ApiException.conflict("Username '" + username + "' is already taken");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("Email '" + email + "' is already registered");
        }

        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setFullName(request.fullName().trim());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(UserRole.OPERATOR);
        user.setActive(true);
        user.setLastLoginAt(Instant.now());
        user = userRepository.save(user);

        JwtService.TokenResult token = jwtService.generateToken(user);
        log.info("New operator registered: {}", user.getUsername());
        return new AuthDTOs.AuthResponse(token.token(), "Bearer", token.expiresAt(), toResponse(user));
    }

    @Transactional(readOnly = true)
    public AuthDTOs.UserResponse getCurrentUser(String username) {
        User user = userRepository.findByUsernameIgnoreCase(username)
            .orElseThrow(() -> ApiException.unauthorized("User not found"));
        return toResponse(user);
    }

    public String encodePassword(String rawPassword) {
        return passwordEncoder.encode(rawPassword);
    }

    public static AuthDTOs.UserResponse toResponse(User user) {
        return new AuthDTOs.UserResponse(
            user.getId(),
            user.getUsername(),
            user.getEmail(),
            user.getFullName(),
            user.getRole(),
            user.isActive(),
            user.getLastLoginAt()
        );
    }
}
