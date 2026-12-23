package com.krikbuzz.live.external;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Real-world scores from CricketData.org, cached because the free plan allows 100 calls a day. */
@Service
public class ExternalMatchService {

    private static final Logger log = LoggerFactory.getLogger(ExternalMatchService.class);
    private static final Duration CACHE_FOR = Duration.ofMinutes(20);

    public record Score(String inning, int runs, int wickets, double overs) {
    }

    public record Match(String id, String name, String status, String venue, boolean live, List<Score> scores) {
    }

    public record Feed(boolean configured, Instant updatedAt, List<Match> matches) {
    }

    private final String apiKey;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private Feed cached;
    private Instant nextFetch = Instant.EPOCH;

    public ExternalMatchService(@Value("${CRICKET_API_KEY:}") String apiKey, ObjectMapper mapper) {
        this.apiKey = apiKey.trim();
        this.mapper = mapper;
        this.cached = new Feed(!this.apiKey.isEmpty(), null, List.of());
    }

    public synchronized Feed currentMatches() {
        if (apiKey.isEmpty() || Instant.now().isBefore(nextFetch)) {
            return cached;
        }
        // Set before calling, so a failing provider cannot use up the daily quota.
        nextFetch = Instant.now().plus(CACHE_FOR);
        try {
            URI uri = URI.create("https://api.cricapi.com/v1/currentMatches?offset=0&apikey="
                    + URLEncoder.encode(apiKey, StandardCharsets.UTF_8));
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4)).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = mapper.readTree(response.body());
            if (response.statusCode() == 200 && "success".equals(root.path("status").asString(""))) {
                cached = new Feed(true, Instant.now(), parse(root));
            } else {
                log.warn("Cricket feed refused the request, HTTP {}", response.statusCode());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            // The message may contain the request URL and key, so log the type only.
            log.warn("Cricket feed unavailable: {}", ex.getClass().getSimpleName());
        }
        return cached;
    }

    static List<Match> parse(JsonNode root) {
        List<Match> matches = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            List<Score> scores = new ArrayList<>();
            for (JsonNode s : item.path("score")) {
                scores.add(new Score(s.path("inning").asString(""), s.path("r").asInt(0),
                        s.path("w").asInt(0), s.path("o").asDouble(0)));
            }
            boolean live = item.path("matchStarted").asBoolean(false) && !item.path("matchEnded").asBoolean(false);
            matches.add(new Match(item.path("id").asString(""), item.path("name").asString(""),
                    item.path("status").asString(""), item.path("venue").asString(""), live, scores));
            if (matches.size() == 8) {
                break;
            }
        }
        return matches;
    }
}
