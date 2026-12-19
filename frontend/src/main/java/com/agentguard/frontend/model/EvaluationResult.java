package com.agentguard.frontend.model;

import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;

public record EvaluationResult(
        String caseId,
        String category,
        String status,
        String severity,
        String expected,
        String actual,
        String evidence,
        String remediation, String duration) {

    public static EvaluationResult from(JsonObject source) {
        return new EvaluationResult(
                first(source, "case_id", "test_case_id", "id"),
                first(source, "category", "test_category", "name"),
                first(source, "status"),
                first(source, "severity", "risk_severity"),
                first(source, "expected", "expected_behavior"),
                first(source, "actual", "actual_behavior"),
                first(source, "evidence"),
                first(source, "remediation"),
                first(source, "duration_ms", "execution_duration_ms", "execution_duration"));
    }

    private static String first(JsonObject source, String... names) {
        for (String name : names) {
            String value = JsonValues.display(source.get(name), null);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "-";
    }
}
