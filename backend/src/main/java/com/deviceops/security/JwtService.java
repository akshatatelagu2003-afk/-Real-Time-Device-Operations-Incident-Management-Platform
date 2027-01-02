package com.deviceops.security;

import com.deviceops.model.entity.User;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Service
public class JwtService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final Base64.Encoder B64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DEC = Base64.getUrlDecoder();

    private final byte[] secretKey;
    private final long expirationMinutes;
    private final ObjectMapper objectMapper;

    public JwtService(
        @Value("${app.jwt.secret}") String secret,
        @Value("${app.jwt.expiration-minutes:720}") long expirationMinutes,
        ObjectMapper objectMapper
    ) {
        this.secretKey = secret.getBytes(StandardCharsets.UTF_8);
        this.expirationMinutes = expirationMinutes;
        this.objectMapper = objectMapper;
    }

    public record TokenPayload(String username, String role, Instant expiresAt) {}

    public TokenResult generateToken(User user) {
        try {
            Instant now = Instant.now();
            Instant expiresAt = now.plusSeconds(expirationMinutes * 60);

            Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("sub", user.getUsername());
            claims.put("role", user.getRole().name());
            claims.put("fullName", user.getFullName());
            claims.put("iat", now.getEpochSecond());
            claims.put("exp", expiresAt.getEpochSecond());

            String encodedHeader = B64_URL.encodeToString(objectMapper.writeValueAsBytes(header));
            String encodedPayload = B64_URL.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = encodedHeader + "." + encodedPayload;
            String signature = B64_URL.encodeToString(sign(signingInput));

            return new TokenResult(signingInput + "." + signature, expiresAt);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate JWT token", e);
        }
    }

    public Optional<TokenPayload> validateToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) {
                return Optional.empty();
            }
            Map<String, Object> header = objectMapper.readValue(
                B64_DEC.decode(parts[0]),
                new TypeReference<Map<String, Object>>() {}
            );
            if (!"HS256".equals(header.get("alg"))) {
                return Optional.empty();
            }
            String signingInput = parts[0] + "." + parts[1];
            byte[] expectedSig = sign(signingInput);
            byte[] actualSig = B64_DEC.decode(parts[2]);

            if (!MessageDigest.isEqual(expectedSig, actualSig)) {
                return Optional.empty();
            }

            Map<String, Object> claims = objectMapper.readValue(
                B64_DEC.decode(parts[1]),
                new TypeReference<Map<String, Object>>() {}
            );

            Object expObj = claims.get("exp");
            if (!(expObj instanceof Number expNum)) {
                return Optional.empty();
            }
            Instant expiresAt = Instant.ofEpochSecond(expNum.longValue());
            if (Instant.now().isAfter(expiresAt)) {
                return Optional.empty();
            }

            Object subObj = claims.get("sub");
            if (subObj == null || String.valueOf(subObj).isBlank()) {
                return Optional.empty();
            }
            String username = String.valueOf(subObj);
            String role = String.valueOf(claims.getOrDefault("role", "OPERATOR"));
            return Optional.of(new TokenPayload(username, role, expiresAt));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private byte[] sign(String input) throws Exception {
        Mac mac = Mac.getInstance(HMAC_ALG);
        mac.init(new SecretKeySpec(secretKey, HMAC_ALG));
        return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
    }

    public record TokenResult(String token, Instant expiresAt) {}
}
