package com.deviceops.simulator;

import java.time.Instant;
import java.util.Map;

public record SimulatedEvent(
    String eventId,
    String deviceId,
    String eventType,
    Instant eventTimestamp,
    Map<String, Object> payload
) {
    public String toJson() {
        StringBuilder sb = new StringBuilder(256);
        sb.append('{');
        sb.append("\"eventId\":\"").append(escape(eventId)).append("\",");
        sb.append("\"deviceId\":\"").append(escape(deviceId)).append("\",");
        sb.append("\"eventType\":\"").append(escape(eventType)).append("\",");
        sb.append("\"eventTimestamp\":\"").append(eventTimestamp.toString()).append("\",");
        sb.append("\"payload\":{");
        boolean first = true;
        for (Map.Entry<String, Object> entry : payload.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(escape(entry.getKey())).append("\":");
            Object val = entry.getValue();
            if (val == null) {
                sb.append("null");
            } else if (val instanceof Number || val instanceof Boolean) {
                sb.append(val);
            } else {
                sb.append('"').append(escape(String.valueOf(val))).append('"');
            }
        }
        sb.append("}}");
        return sb.toString();
    }

    static String escape(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length() + 8);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
