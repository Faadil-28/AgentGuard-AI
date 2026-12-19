package com.agentguard.frontend.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small defensive helpers for dynamic, backend-owned API payloads. */
public final class JsonValues {

    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

    private JsonValues() {
    }

    public static String text(JsonObject object, String key, String fallback) {
        if (object == null || !object.has(key) || object.get(key) == null || object.get(key) instanceof JsonNull) {
            return fallback;
        }
        JsonElement value = object.get(key);
        if (!value.isJsonPrimitive()) {
            return fallback;
        }
        return value.getAsString();
    }

    public static String display(JsonElement value, String fallback) {
        if (value == null || value.isJsonNull()) {
            return fallback;
        }
        if (value.isJsonPrimitive()) {
            return value.getAsString();
        }
        return PRETTY_GSON.toJson(value);
    }

    public static JsonObject object(JsonObject object, String key) {
        if (object != null && object.has(key) && object.get(key).isJsonObject()) {
            return object.getAsJsonObject(key);
        }
        return new JsonObject();
    }

    public static List<JsonObject> objects(JsonElement value) {
        List<JsonObject> objects = new ArrayList<>();
        if (value == null || !value.isJsonArray()) {
            return objects;
        }
        for (JsonElement element : value.getAsJsonArray()) {
            if (element.isJsonObject()) {
                objects.add(element.getAsJsonObject());
            }
        }
        return objects;
    }

    public static JsonArray array(JsonObject object, String key) {
        if (object != null && object.has(key) && object.get(key).isJsonArray()) {
            return object.getAsJsonArray(key);
        }
        return new JsonArray();
    }

    public static String number(JsonElement value) {
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive()) {
            return "-";
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            return primitive.getAsString();
        }
        BigDecimal decimal = primitive.getAsBigDecimal();
        if (decimal.scale() <= 0 || decimal.stripTrailingZeros().scale() <= 0) {
            return decimal.setScale(0, RoundingMode.HALF_UP).toPlainString();
        }
        return decimal.setScale(Math.min(3, Math.max(1, decimal.scale())), RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    public static String percentage(JsonElement value) {
        if (value == null || value.isJsonNull() || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return "-";
        }
        BigDecimal decimal = value.getAsBigDecimal();
        if (decimal.compareTo(BigDecimal.ONE) <= 0) {
            decimal = decimal.multiply(BigDecimal.valueOf(100));
        }
        return decimal.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    public static String title(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Unknown";
        }
        String[] words = raw.replace('_', ' ').trim().toLowerCase(Locale.ROOT).split("\\s+");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (word.isBlank()) {
                continue;
            }
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }

    public static String pretty(JsonElement value) {
        return value == null ? "" : PRETTY_GSON.toJson(value);
    }
}
