package com.krikbuzz.live.ai;

import com.krikbuzz.live.ai.LlmException.Reason;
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
                throw new LlmException(Reason.PROVIDER_ERROR, "Gemini returned HTTP " + res.statusCode());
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
}
