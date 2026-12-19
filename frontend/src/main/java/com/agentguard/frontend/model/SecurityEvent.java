package com.agentguard.frontend.model;

import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;

public record SecurityEvent(String timestamp, String eventType, String status, String detail) {

    public static SecurityEvent from(JsonObject source) {
        return new SecurityEvent(
                first(source, "created_at", "timestamp"),
                first(source, "action", "event_type"),
                first(source, "outcome", "status"),
                JsonValues.display(source.get("metadata"), "No detail returned."));
    }

    private static String first(JsonObject source, String... keys) {
        for (String key : keys) {
            String value = JsonValues.text(source, key, null);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "-";
    }
}
