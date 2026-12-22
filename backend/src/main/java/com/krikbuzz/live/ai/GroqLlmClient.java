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
 * Groq OpenAI-compatible chat completions REST client.
 */
public class GroqLlmClient implements LlmClient {

    private static final String DEFAULT_BASE_URL = "https://api.groq.com/openai/v1";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final LlmBudgetManager budgetManager;
    private final String baseUrl;
    private final String model;
    private final String apiKey;

    public GroqLlmClient(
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
        return "groq";
    }

    @Override
    public String complete(String systemPrompt, String userPrompt, LlmPriority priority, Duration timeout) {
        if (!isEnabled()) {
            throw new LlmException(Reason.DISABLED, "Groq API key is missing");
        }
        if (!budgetManager.tryAcquire(priority)) {
            throw new LlmException(Reason.BUDGET_EXHAUSTED, "LLM RPM budget exhausted for " + priority);
        }

        String url = baseUrl + "/chat/completions";
        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.0,
                "max_tokens", 128,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                )
        );

        try {
            String jsonBody = objectMapper.writeValueAsString(body);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .timeout(timeout)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                throw new LlmException(Reason.PROVIDER_ERROR, "Groq returned HTTP " + res.statusCode());
            }

            JsonNode root = objectMapper.readTree(res.body());
            JsonNode textNode = root.path("choices").path(0).path("message").path("content");
            if (textNode.isMissingNode() || textNode.isNull()) {
                throw new LlmException(Reason.PROVIDER_ERROR, "Groq response contained no message content");
            }
            return textNode.asString().trim();
        } catch (HttpTimeoutException ex) {
            throw new LlmException(Reason.TIMEOUT, "Groq call timed out after " + timeout.toMillis() + " ms", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new LlmException(Reason.PROVIDER_ERROR, "Groq call interrupted", ex);
        } catch (IOException ex) {
            throw new LlmException(Reason.PROVIDER_ERROR, "Groq IO failure: " + ex.getMessage(), ex);
        }
    }
}
