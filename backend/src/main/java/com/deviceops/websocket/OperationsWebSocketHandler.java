package com.deviceops.websocket;

import com.deviceops.security.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class OperationsWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(OperationsWebSocketHandler.class);

    private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();
    private final JwtService jwtService;

    public OperationsWebSocketHandler(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        String token = null;
        if (session.getUri() != null) {
            token = UriComponentsBuilder.fromUri(session.getUri())
                .build()
                .getQueryParams()
                .getFirst("token");
        }

        if (jwtService.validateToken(token).isEmpty()) {
            log.warn("Rejected unauthenticated WebSocket connection: {}", session.getId());
            session.close(CloseStatus.POLICY_VIOLATION.withReason("Invalid or missing JWT token"));
            return;
        }

        sessions.add(session);
        log.info("WebSocket client connected: {} (active sessions: {})", session.getId(), sessions.size());
        safeSend(session, new TextMessage("{\"type\":\"CONNECTED\",\"message\":\"Live operations stream active\"}"));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        if ("PING".equalsIgnoreCase(message.getPayload().trim())) {
            safeSend(session, new TextMessage("{\"type\":\"PONG\"}"));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info("WebSocket client disconnected: {} (active sessions: {})", session.getId(), sessions.size());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.debug("WebSocket transport error for {}: {}", session.getId(), exception.getMessage());
        sessions.remove(session);
    }

    public void broadcast(String jsonPayload) {
        TextMessage message = new TextMessage(jsonPayload);
        for (WebSocketSession session : sessions) {
            safeSend(session, message);
        }
    }

    private void safeSend(WebSocketSession session, TextMessage message) {
        if (session == null || !session.isOpen()) {
            sessions.remove(session);
            return;
        }
        synchronized (session) {
            if (!session.isOpen()) {
                sessions.remove(session);
                return;
            }
            try {
                session.sendMessage(message);
            } catch (IOException e) {
                log.debug("Failed to push WS message to {}: {}", session.getId(), e.getMessage());
                sessions.remove(session);
            }
        }
    }

    public int getActiveSessionCount() {
        return sessions.size();
    }
}
