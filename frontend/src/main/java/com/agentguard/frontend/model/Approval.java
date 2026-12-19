package com.agentguard.frontend.model;

import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;

public record Approval(String id, String title, String status, String requestedAt, String decisionNote, String reviewer, String reviewedAt) {

    public static Approval from(JsonObject source) {
        return new Approval(
                JsonValues.text(source, "id", "-"),
                JsonValues.text(source, "title", "Untitled review"),
                JsonValues.text(source, "status", "UNVERIFIED"),
                JsonValues.text(source, "created_at", JsonValues.text(source, "requested_at", "-")),
                JsonValues.text(source, "decision_note", "-"),
                JsonValues.text(source,"reviewer","—"), JsonValues.text(source,"reviewed_at","—"));
    }
}
