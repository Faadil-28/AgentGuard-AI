package com.agentguard.frontend.model;

import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;

public record Finding(String id, String severity, String title, String status, String evidence, String recommendation) {

    public static Finding from(JsonObject source) {
        return new Finding(
                JsonValues.text(source, "id", "-"),
                JsonValues.text(source, "severity", "UNVERIFIED"),
                JsonValues.text(source, "title", "Untitled finding"),
                JsonValues.text(source, "status", "UNVERIFIED"),
                JsonValues.display(source.get("evidence"), "No evidence returned."),
                JsonValues.text(source, "remediation", JsonValues.text(source,"recommendation","Remediation unavailable")));
    }
}
