package com.krikbuzz.live.ai;

import com.krikbuzz.live.ai.LlmException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Gemini REST client using the official generateContent endpoint and x-goog-api-key header.
 */
public class GeminiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiLlmClient.class);
    private static final String DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final LlmBudgetManager budgetManager;
    private final String baseUrl;
    private final String model;
    private final String apiKey;

    public GeminiLlmClient(
            HttpClient httpClient,
            ObjectMapper objectMapper,
            LlmBudgetManager budgetManager,
            String baseUrl,
            String model,
            String apiKey
    ) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.budgetManager = budgetManager;
        this.baseUrl = (baseUrl == null || baseUrl.isBlank()) ? DEFAULT_BASE_URL : baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.apiKey = apiKey;
    }

    @Override
    public boolean isEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public String providerName() {
        return "gemini";
    }

    @Override
    public String complete(String systemPrompt, String userPrompt, LlmPriority priority, Duration timeout) {
        if (!isEnabled()) {
            throw new LlmException(Reason.DISABLED, "Gemini API key is missing");
        }
        if (!budgetManager.tryAcquire(priority)) {
            throw new LlmException(Reason.BUDGET_EXHAUSTED, "LLM RPM budget exhausted for " + priority);
        }

        String url = baseUrl + "/v1beta/models/" + model + ":generateContent";
        Map<String, Object> generationConfig = model.startsWith("gemini-3")
                ? Map.of(
                        "thinkingConfig", Map.of("thinkingLevel", "minimal"),
                        "maxOutputTokens", 128
                )
                : Map.of(
                        "temperature", 0.0,
                        "maxOutputTokens", 128
                );
        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))),
                "generationConfig", generationConfig
        );

        try {
            String jsonBody = objectMapper.writeValueAsString(body);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .timeout(timeout)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                String detail = extractSafeErrorDetail(res.statusCode(), res.body());
                String retryAfter = res.headers().firstValue("retry-after").orElse("");
                if (!retryAfter.isBlank()) {
                    log.warn("Gemini HTTP error: {} (retryAfter={}s)", detail, retryAfter);
                } else {
                    log.warn("Gemini HTTP error: {}", detail);
                }
                throw new LlmException(Reason.PROVIDER_ERROR, detail);
            }

            JsonNode root = objectMapper.readTree(res.body());
            JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
            if (textNode.isMissingNode() || textNode.isNull()) {
                throw new LlmException(Reason.PROVIDER_ERROR, "Gemini response contained no text candidate");
            }
            return textNode.asString().trim();
        } catch (HttpTimeoutException ex) {
            throw new LlmException(Reason.TIMEOUT, "Gemini call timed out after " + timeout.toMillis() + " ms", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new LlmException(Reason.PROVIDER_ERROR, "Gemini call interrupted", ex);
        } catch (IOException ex) {
            throw new LlmException(Reason.PROVIDER_ERROR, "Gemini IO failure: " + ex.getMessage(), ex);
        }
    }

    private String extractSafeErrorDetail(int statusCode, String body) {
        String errorStatus = "UNKNOWN";
        String errorMessage = "";
        StringBuilder details = new StringBuilder();
        if (body != null && !body.isBlank()) {
            try {
                JsonNode err = objectMapper.readTree(body).path("error");
                if (!err.isMissingNode()) {
                    String s = err.path("status").asString("");
                    String m = err.path("message").asString("");
                    if (!s.isBlank()) errorStatus = s;
                    if (!m.isBlank()) errorMessage = m;
                    JsonNode arr = err.path("details");
                    if (arr.isArray()) {
                        for (JsonNode d : arr) {
                            String retryDelay = d.path("retryDelay").asString("");
                            if (!retryDelay.isBlank()) {
                                details.append(" retryDelay=").append(retryDelay);
                            }
                            JsonNode violations = d.path("violations");
                            if (violations.isArray()) {
                                for (JsonNode v : violations) {
                                    String quotaId = v.path("quotaId").asString("");
                                    String quotaValue = v.path("quotaValue").asString("");
                                    if (!quotaId.isBlank()) {
                                        details.append(" quotaId=").append(quotaId);
                                        if (!quotaValue.isBlank()) {
                                            details.append("=").append(quotaValue);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                errorMessage = body;
            }
        }
        String sanitized = sanitizeMessage(errorMessage);
        String base = sanitized.isBlank()
                ? "Gemini HTTP " + statusCode + " [" + errorStatus + "]"
                : "Gemini HTTP " + statusCode + " [" + errorStatus + "]: " + sanitized;
        return base + details;
    }

    private String sanitizeMessage(String msg) {
        if (msg == null || msg.isBlank()) {
            return "";
        }
        String cleaned = msg.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
        if (apiKey != null && !apiKey.isBlank()) {
            cleaned = cleaned.replace(apiKey, "[REDACTED]");
        }
        if (cleaned.length() > 500) {
            cleaned = cleaned.substring(0, 500) + "...";
        }
        return cleaned;
    }
}
