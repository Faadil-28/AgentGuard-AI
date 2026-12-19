package com.agentguard.frontend.service;

public record ApiResponse<T>(boolean successful, int statusCode, T body, String error) {

    public static <T> ApiResponse<T> success(int statusCode, T body) {
        return new ApiResponse<>(true, statusCode, body, null);
    }

    public static <T> ApiResponse<T> failure(int statusCode, String error) {
        return new ApiResponse<>(false, statusCode, null, error);
    }
}
