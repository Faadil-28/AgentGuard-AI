package com.agentguard.frontend.service;

public record BinaryApiResponse(boolean successful, int statusCode, byte[] body, String error) {

    public static BinaryApiResponse success(int statusCode, byte[] body) {
        return new BinaryApiResponse(true, statusCode, body, null);
    }

    public static BinaryApiResponse failure(int statusCode, String error) {
        return new BinaryApiResponse(false, statusCode, null, error);
    }
}
