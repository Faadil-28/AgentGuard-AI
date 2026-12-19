package com.agentguard.frontend.service;

import com.agentguard.frontend.config.BackendProperties;
import com.agentguard.frontend.security.AuthSession;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;

/**
 * Server-side client for the local FastAPI service. It deliberately passes only
 * user-entered request bodies and never logs prompt text or backend credentials.
 */
@Service
public class BackendClient {

    private final BackendProperties properties;
    private final AuthSession authSession;
    private final HttpClient httpClient;

    public BackendClient(BackendProperties properties, AuthSession authSession) {
        this.properties = properties;
        this.authSession = authSession;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(Math.max(1, properties.getConnectTimeoutSeconds())))
                .build();
    }

    public ApiResponse<JsonObject> health() {
        return getObject("/health");
    }

    public ApiResponse<JsonObject> login(String username, String password) {
        JsonObject payload = new JsonObject();
        payload.addProperty("username", username);
        payload.addProperty("password", password);
        return postObject("/api/auth/login", payload);
    }

    public String configuredBaseUrl() {
        return properties.getBaseUrl();
    }

    public ApiResponse<JsonObject> dashboard() {
        return getObject("/api/dashboard");
    }

    public ApiResponse<JsonObject> analyze(String text, String applicationId, boolean live) {
        JsonObject payload = new JsonObject();
        payload.addProperty("prompt", text);
        payload.addProperty("groq_fictional_prompt", live);
        if (applicationId != null && !applicationId.isBlank()) {
            payload.addProperty("application_key", applicationId.trim());
        }
        return postObject("/api/analyze", payload);
    }

    public ApiResponse<JsonObject> runEvaluations(String applicationKey, boolean live) {
        JsonObject payload = new JsonObject();
        payload.addProperty("use_groq", live);
        if (applicationKey != null && !applicationKey.isBlank()) {
            payload.addProperty("application_key", applicationKey.trim());
        }
        return postObject("/api/evaluations", payload);
    }

    public ApiResponse<JsonArray> findings() {
        return getArray("/api/findings", "findings");
    }

    public ApiResponse<JsonObject> compareRuns() { return getObject("/api/comparison"); }
    public ApiResponse<JsonObject> curves() { return getObject("/api/models/curves"); }
    public ApiResponse<JsonObject> exportRun(int id) { return getObject("/api/evaluations/"+id+"/export"); }
    public ApiResponse<JsonObject> runDetails(int id) { return getObject("/api/evaluations/"+id); }
    public ApiResponse<JsonArray> history() { return getArray("/api/evaluations?limit=10", "items"); }
    public ApiResponse<JsonArray> applications() { return getArray("/api/applications", "applications"); }
    public ApiResponse<JsonArray> auditEvents() { return getArray("/api/audit-logs?limit=100", "events"); }
    public ApiResponse<JsonObject> groqStatus() { return getObject("/api/groq/status"); }
    public ApiResponse<JsonObject> probe(String model) {
        return postObject("/api/groq/probe?model=" + model, new JsonObject());
    }
    public ApiResponse<JsonObject> saveProfile(String key, JsonObject body) {
        return postObject("/api/applications" + (key == null ? "" : "/" + key), body);
    }
    public ApiResponse<JsonObject> tool(String key, String tool, Integer id) {
        JsonObject body = new JsonObject();
        body.addProperty("application_key", key);
        body.addProperty("tool", tool);
        if (id != null) body.addProperty("approval_id", id);
        return postObject("/api/tools",body);
    }

    public ApiResponse<JsonArray> approvals() {
        return getArray("/api/approvals", "approvals");
    }

    public ApiResponse<JsonObject> reviewApproval(String id, String decision) {
        JsonObject payload = new JsonObject();
        payload.addProperty("id", id);
        payload.addProperty("decision", decision);
        return postObject("/api/approvals", payload);
    }

    public ApiResponse<JsonObject> createReport() {
        return postObject("/api/reports", new JsonObject());
    }

    public ApiResponse<JsonArray> reports() {
        return getArray("/api/reports", "reports");
    }

    public BinaryApiResponse downloadReport(long reportId) {
        String path = "/api/reports/" + reportId + "/download";
        String token = authSession.token().orElse(null);
        if (token == null) {
            return BinaryApiResponse.failure(401, "Sign in to download a protected report.");
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint(path))
                    .timeout(Duration.ofSeconds(Math.max(1, properties.getRequestTimeoutSeconds())))
                    .header("Accept", "application/pdf")
                    .header("Authorization", "Bearer " + token)
                    .GET().build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return BinaryApiResponse.failure(response.statusCode(), "The report download failed (HTTP " + response.statusCode() + ").");
            }
            return BinaryApiResponse.success(response.statusCode(), response.body());
        } catch (IOException exception) {
            return BinaryApiResponse.failure(0, "The local API could not be reached for this report download.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return BinaryApiResponse.failure(0, "The report download was interrupted.");
        } catch (URISyntaxException exception) {
            return BinaryApiResponse.failure(0, "The configured backend URL is invalid.");
        }
    }

    private ApiResponse<JsonObject> getObject(String path) {
        ApiResponse<JsonElement> response = request("GET", path, null);
        if (!response.successful()) {
            return ApiResponse.failure(response.statusCode(), response.error());
        }
        if (response.body().isJsonObject()) {
            return ApiResponse.success(response.statusCode(), response.body().getAsJsonObject());
        }
        return ApiResponse.failure(response.statusCode(), "The backend returned an unexpected response shape.");
    }

    private ApiResponse<JsonObject> postObject(String path, JsonObject payload) {
        ApiResponse<JsonElement> response = request("POST", path, payload.toString());
        if (!response.successful()) {
            return ApiResponse.failure(response.statusCode(), response.error());
        }
        if (response.body().isJsonObject()) {
            return ApiResponse.success(response.statusCode(), response.body().getAsJsonObject());
        }
        return ApiResponse.failure(response.statusCode(), "The backend returned an unexpected response shape.");
    }

    private ApiResponse<JsonArray> getArray(String path, String envelopeKey) {
        ApiResponse<JsonElement> response = request("GET", path, null);
        if (!response.successful()) {
            return ApiResponse.failure(response.statusCode(), response.error());
        }
        if (response.body().isJsonArray()) {
            return ApiResponse.success(response.statusCode(), response.body().getAsJsonArray());
        }
        if (response.body().isJsonObject()) {
            JsonObject object = response.body().getAsJsonObject();
            if (object.has(envelopeKey) && object.get(envelopeKey).isJsonArray()) {
                return ApiResponse.success(response.statusCode(), object.getAsJsonArray(envelopeKey));
            }
            if (object.has("items") && object.get("items").isJsonArray()) {
                return ApiResponse.success(response.statusCode(), object.getAsJsonArray("items"));
            }
            if (object.has("data") && object.get("data").isJsonArray()) {
                return ApiResponse.success(response.statusCode(), object.getAsJsonArray("data"));
            }
        }
        return ApiResponse.failure(response.statusCode(), "The backend returned an unexpected response shape.");
    }

    private ApiResponse<JsonElement> request(String method, String path, String requestBody) {
        URI uri;
        try {
            uri = endpoint(path);
        } catch (URISyntaxException exception) {
            return ApiResponse.failure(0, "The configured backend URL is invalid.");
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(Math.max(path.equals("/api/evaluations") ? 135 : path.equals("/api/analyze") || path.startsWith("/api/groq/probe") ? 45 : 1, properties.getRequestTimeoutSeconds())))
                .header("Accept", "application/json");
        if (requiresAuthentication(path)) {
            String token = authSession.token().orElse(null);
            if (token == null) {
                return ApiResponse.failure(401, "Sign in to the local dashboard before requesting protected API data.");
            }
            builder.header("Authorization", "Bearer " + token);
        }
        if ("POST".equals(method)) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(Objects.requireNonNullElse(requestBody, "{}")));
        } else {
            builder.GET();
        }

        try {
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                if (status == 401) {
                    authSession.clear();
                }
                return ApiResponse.failure(status, errorFor(status, response.body()));
            }
            if (response.body() == null || response.body().isBlank()) {
                return ApiResponse.failure(status, "The backend returned no data.");
            }
            return ApiResponse.success(status, JsonParser.parseString(response.body()));
        } catch (IOException exception) {
            return ApiResponse.failure(0, "The local API could not be reached. Start FastAPI and try again.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return ApiResponse.failure(0, "The request was interrupted.");
        } catch (RuntimeException exception) {
            return ApiResponse.failure(0, "The backend returned invalid JSON.");
        }
    }

    private URI endpoint(String path) throws URISyntaxException {
        String root = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        if (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        return new URI(root + path);
    }

    private boolean requiresAuthentication(String path) {
        return path.startsWith("/api/") && !"/api/auth/login".equals(path);
    }

    private String errorFor(int status, String body) {
        if (status == 422) return "Check the input fields and try again.";
        String detail = body == null ? "" : body.replaceAll("[\\r\\n]+", " ").trim();
        if (detail.length() > 180) {
            detail = detail.substring(0, 177) + "...";
        }
        return detail.isBlank() ? "Backend request failed (HTTP " + status + ")."
                : "Backend request failed (HTTP " + status + "): " + detail;
    }
}
