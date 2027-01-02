package com.deviceops.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String ATTR_USERNAME = "authenticatedUsername";
    public static final String ATTR_ROLE = "authenticatedRole";
    public static final String DEVICE_API_KEY_HEADER = "X-Device-API-Key";

    private final JwtService jwtService;
    private final String simulatorApiKey;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(
        JwtService jwtService,
        @Value("${app.simulator.api-key}") String simulatorApiKey,
        ObjectMapper objectMapper
    ) {
        this.jwtService = jwtService;
        this.simulatorApiKey = simulatorApiKey;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // Allow CORS preflight requests
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        String path = request.getRequestURI();

        // Public endpoints
        if (path.equals("/api/health")
            || path.equals("/api/auth/login")
            || path.equals("/api/auth/register")) {
            return true;
        }

        // Event ingestion & simulator device sync support X-Device-API-Key or Bearer JWT
        if ((HttpMethod.POST.matches(request.getMethod())
                && (path.equals("/api/events") || path.equals("/api/events/batch")))
            || (HttpMethod.GET.matches(request.getMethod()) && path.equals("/api/devices"))) {
            String apiKey = request.getHeader(DEVICE_API_KEY_HEADER);
            if (apiKey != null && constantTimeEquals(apiKey, simulatorApiKey)) {
                request.setAttribute(ATTR_USERNAME, "device-simulator");
                request.setAttribute(ATTR_ROLE, "DEVICE");
                return true;
            }
        }

        // Standard Bearer JWT check for all operator endpoints
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7).trim();
            Optional<JwtService.TokenPayload> payloadOpt = jwtService.validateToken(token);
            if (payloadOpt.isPresent()) {
                String username = payloadOpt.get().username();
                String role = payloadOpt.get().role();
                if (requiresAdmin(request.getMethod(), path) && !"ADMIN".equalsIgnoreCase(role)) {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    Map<String, Object> forbidden = Map.of(
                        "timestamp", Instant.now().toString(),
                        "status", 403,
                        "error", "Forbidden",
                        "message", "ADMIN role is required for this operation"
                    );
                    response.getWriter().write(objectMapper.writeValueAsString(forbidden));
                    return false;
                }
                request.setAttribute(ATTR_USERNAME, username);
                request.setAttribute(ATTR_ROLE, role);
                return true;
            }
        }

        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        Map<String, Object> body = Map.of(
            "timestamp", Instant.now().toString(),
            "status", 401,
            "error", "Unauthorized",
            "message", "Valid Bearer token (or X-Device-API-Key for event ingestion) is required"
        );
        response.getWriter().write(objectMapper.writeValueAsString(body));
        return false;
    }

    private boolean requiresAdmin(String method, String path) {
        boolean isWrite = HttpMethod.POST.matches(method)
            || HttpMethod.PUT.matches(method)
            || HttpMethod.PATCH.matches(method)
            || HttpMethod.DELETE.matches(method);
        if (!isWrite) {
            return false;
        }
        return path.startsWith("/api/devices")
            || path.startsWith("/api/rules")
            || path.equals("/api/notifications/simulate-outage");
    }

    private boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
            a.getBytes(StandardCharsets.UTF_8),
            b.getBytes(StandardCharsets.UTF_8)
        );
    }
}
