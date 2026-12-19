package com.agentguard.frontend.model;

import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;

public record Report(String id, String status, String createdAt, String downloadUrl) {

    public static Report from(JsonObject source) {
        return new Report(
                first(source, "id", "report_id"),
                JsonValues.text(source, "status", "Available"),
                first(source, "created_at", "timestamp", "generated_at"),
                JsonValues.text(source, "download_url", ""));
    }

    private static String first(JsonObject source, String... names) {
        for (String name : names) {
            String value = JsonValues.text(source, name, null);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "-";
    }
}
