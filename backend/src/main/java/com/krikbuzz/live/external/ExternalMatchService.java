package com.krikbuzz.live.external;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Real-world match scores from CricketData.org (currentMatches + matches).
 * Cached on the server for 40 minutes with a hard daily UTC cap (90 calls) so
 * total usage stays comfortably below the free plan's 100 calls/day limit.
 */
@Service
public class ExternalMatchService {

    private static final Logger log = LoggerFactory.getLogger(ExternalMatchService.class);
    static final String BASE_URL = "https://api.cricapi.com/v1";
    static final Duration DEFAULT_CACHE_FOR = Duration.ofMinutes(40);
    static final int DEFAULT_MAX_DAILY_CALLS = 90;
    static final int MAX_PER_STATE = 12;
    static final Duration UNSTARTED_STALE_AFTER = Duration.ofHours(12);
    private static final int QUOTA_SAFETY_MARGIN = 5;

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter IST_FORMATTER =
            DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a 'IST'", Locale.ENGLISH);

    public record Score(String inning, int runs, int wickets, double overs) {
    }

    public record Match(
            String id,
            String name,
            String status,
            String venue,
            boolean live,
            List<Score> scores,
            String state,
            String matchType,
            List<String> teams,
            String startTimeUtc,
            String startTimeIst
    ) {
    }

    public record Feed(
            boolean configured,
            Instant updatedAt,
            List<Match> matches,
            List<Match> live,
            List<Match> upcoming,
            List<Match> results,
            boolean stale,
            String error,
            int cacheMinutes
    ) {
    }

    record ApiResponse(int statusCode, String body) {
    }

    @FunctionalInterface
    interface Fetcher {
        ApiResponse get(URI uri) throws Exception;
    }

    private final String apiKey;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Duration cacheFor;
    private final int maxDailyCalls;
    private final Fetcher fetcher;

    private Feed cached;
    private Instant nextFetch = Instant.EPOCH;
    private LocalDate usageDay;
    private int callsToday;
    private int providerLimit = 100;

    @Autowired
    public ExternalMatchService(@Value("${CRICKET_API_KEY:}") String apiKey, ObjectMapper mapper) {
        this(apiKey, mapper, Clock.systemUTC(), DEFAULT_CACHE_FOR, DEFAULT_MAX_DAILY_CALLS, defaultFetcher());
    }

    ExternalMatchService(
            String apiKey,
            ObjectMapper mapper,
            Clock clock,
            Duration cacheFor,
            int maxDailyCalls,
            Fetcher fetcher
    ) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.mapper = mapper;
        this.clock = clock;
        this.cacheFor = cacheFor;
        this.maxDailyCalls = maxDailyCalls;
        this.fetcher = fetcher;
        this.usageDay = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        this.cached = emptyFeed(!this.apiKey.isEmpty(), null);
    }

    private static Fetcher defaultFetcher() {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        return uri -> {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            return new ApiResponse(response.statusCode(), response.body());
        };
    }

    public synchronized Feed currentMatches() {
        if (apiKey.isEmpty()) {
            return cached;
        }
        Instant now = clock.instant();
        if (now.isBefore(nextFetch)) {
            return cached;
        }
        rollDayIfNeeded(now);

        // Enforce daily safety cap so total usage never hits 100 calls/day.
        int effectiveCap = Math.min(maxDailyCalls, Math.max(0, providerLimit - QUOTA_SAFETY_MARGIN));
        if (callsToday >= effectiveCap) {
            boolean hasData = !cached.matches().isEmpty();
            String msg = hasData
                    ? "Daily CricketData.org quota limit reached. Showing last cached matches."
                    : "Daily CricketData.org quota limit reached. Real matches will resume tomorrow.";
            cached = new Feed(true, cached.updatedAt(), cached.matches(), cached.live(),
                    cached.upcoming(), cached.results(), hasData, msg, cacheMinutes());
            nextFetch = startOfNextUtcDay(now);
            return cached;
        }

        // Advance nextFetch before calling upstream so failures cannot drain quota.
        nextFetch = now.plus(cacheFor);

        List<Match> currentList = null;
        List<Match> scheduleList = null;
        boolean currentFailed = false;
        boolean scheduleFailed = false;

        currentList = fetchEndpoint("currentMatches", now);
        if (currentList == null) {
            currentFailed = true;
        }

        // Check cap again before making the second call.
        if (callsToday < Math.min(maxDailyCalls, Math.max(0, providerLimit - QUOTA_SAFETY_MARGIN))) {
            scheduleList = fetchEndpoint("matches", now);
            if (scheduleList == null) {
                scheduleFailed = true;
            }
        } else {
            scheduleFailed = true;
        }

        if (currentFailed && scheduleFailed) {
            boolean hasData = !cached.matches().isEmpty();
            String msg = hasData
                    ? "Could not refresh CricketData.org feed right now. Showing last cached matches."
                    : "Real match scores are temporarily unavailable from CricketData.org.";
            cached = new Feed(true, cached.updatedAt(), cached.matches(), cached.live(),
                    cached.upcoming(), cached.results(), hasData, msg, cacheMinutes());
            return cached;
        }

        List<Match> merged = merge(
                currentList == null ? List.of() : currentList,
                scheduleList == null ? List.of() : scheduleList
        );
        List<Match> live = capAndSort(merged, "LIVE");
        List<Match> upcoming = capAndSort(merged, "UPCOMING");
        List<Match> results = capAndSort(merged, "RESULT");

        List<Match> combined = new ArrayList<>(live.size() + upcoming.size() + results.size());
        combined.addAll(live);
        combined.addAll(upcoming);
        combined.addAll(results);

        String partialError = (currentFailed || scheduleFailed)
                ? "Some CricketData.org match feeds could not be refreshed right now."
                : null;
        cached = new Feed(
                true,
                now,
                List.copyOf(combined),
                List.copyOf(live),
                List.copyOf(upcoming),
                List.copyOf(results),
                currentFailed || scheduleFailed,
                partialError,
                cacheMinutes()
        );
        return cached;
    }

    private List<Match> fetchEndpoint(String endpoint, Instant now) {
        callsToday++;
        try {
            String encodedKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
            URI uri = URI.create(BASE_URL + "/" + endpoint + "?offset=0&apikey=" + encodedKey);
            ApiResponse response = fetcher.get(uri);
            if (response == null || response.body() == null || response.body().isBlank()) {
                log.warn("CricketData {} returned empty body", endpoint);
                return null;
            }
            JsonNode root = mapper.readTree(response.body());
            updateQuotaFromInfo(root.path("info"));
            if (response.statusCode() == 200 && "success".equals(root.path("status").asString(""))) {
                return parse(root, now);
            }
            log.warn("CricketData {} refused the request, HTTP {}", endpoint, response.statusCode());
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("CricketData {} interrupted", endpoint);
            return null;
        } catch (Exception ex) {
            // Exception messages may include the URI containing the API key; log the type only.
            log.warn("CricketData {} unavailable: {}", endpoint, ex.getClass().getSimpleName());
            return null;
        }
    }

    private void updateQuotaFromInfo(JsonNode info) {
        if (info == null || info.isMissingNode()) {
            return;
        }
        int hitsToday = info.path("hitsToday").asInt(-1);
        int hitsLimit = info.path("hitsLimit").asInt(-1);
        if (hitsToday >= 0) {
            callsToday = Math.max(callsToday, hitsToday);
        }
        if (hitsLimit > 0) {
            providerLimit = hitsLimit;
        }
    }

    private void rollDayIfNeeded(Instant now) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        if (!today.equals(usageDay)) {
            usageDay = today;
            callsToday = 0;
        }
    }

    private Instant startOfNextUtcDay(Instant now) {
        return LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private int cacheMinutes() {
        return (int) Math.max(1, cacheFor.toMinutes());
    }

    int getCallsToday() {
        return callsToday;
    }

    private Feed emptyFeed(boolean configured, String error) {
        return new Feed(configured, null, List.of(), List.of(), List.of(), List.of(), false, error, cacheMinutes());
    }

    static List<Match> parse(JsonNode root) {
        return parse(root, Instant.now());
    }

    static List<Match> parse(JsonNode root, Instant now) {
        List<Match> matches = new ArrayList<>();
        JsonNode data = root.path("data");
        if (!data.isArray()) {
            return matches;
        }
        for (JsonNode item : data) {
            List<Score> scores = new ArrayList<>();
            for (JsonNode s : item.path("score")) {
                scores.add(new Score(
                        s.path("inning").asString("").trim(),
                        s.path("r").asInt(0),
                        s.path("w").asInt(0),
                        s.path("o").asDouble(0)
                ));
            }
            boolean matchStarted = item.path("matchStarted").asBoolean(false);
            boolean matchEnded = item.path("matchEnded").asBoolean(false);
            String status = item.path("status").asString("").trim();
            String startTimeUtc = normalizeUtcIso(item.path("dateTimeGMT").asString(""));
            Instant startInstant = parseInstantOrNull(startTimeUtc);

            String state = resolveState(matchStarted, matchEnded, status, scores.isEmpty(), startInstant, now);
            if (state == null) {
                // Skip stale unstarted fixtures (e.g. "Tbc vs Tbc" days in the past with no scores).
                continue;
            }
            boolean live = "LIVE".equals(state);
            String startTimeIst = formatIst(startTimeUtc);

            matches.add(new Match(
                    item.path("id").asString("").trim(),
                    item.path("name").asString("").trim(),
                    status,
                    item.path("venue").asString("").trim(),
                    live,
                    List.copyOf(scores),
                    state,
                    item.path("matchType").asString("").trim().toLowerCase(Locale.ROOT),
                    extractTeams(item),
                    startTimeUtc,
                    startTimeIst
            ));
        }
        return matches;
    }

    static List<Match> merge(List<Match> primary, List<Match> secondary) {
        Map<String, Match> byKey = new LinkedHashMap<>();
        for (Match m : primary) {
            byKey.put(matchKey(m), m);
        }
        for (Match m : secondary) {
            String key = matchKey(m);
            Match existing = byKey.get(key);
            if (existing == null) {
                byKey.put(key, m);
            } else {
                byKey.put(key, fillMissing(existing, m));
            }
        }
        return new ArrayList<>(byKey.values());
    }

    private static Match fillMissing(Match primary, Match fallback) {
        String venue = primary.venue().isEmpty() ? fallback.venue() : primary.venue();
        String matchType = primary.matchType().isEmpty() ? fallback.matchType() : primary.matchType();
        List<String> teams = primary.teams().isEmpty() ? fallback.teams() : primary.teams();
        List<Score> scores = primary.scores().isEmpty() ? fallback.scores() : primary.scores();
        String startUtc = primary.startTimeUtc() == null ? fallback.startTimeUtc() : primary.startTimeUtc();
        String startIst = primary.startTimeIst() == null ? fallback.startTimeIst() : primary.startTimeIst();
        String status = primary.status().isEmpty() ? fallback.status() : primary.status();
        return new Match(
                primary.id().isEmpty() ? fallback.id() : primary.id(),
                primary.name().isEmpty() ? fallback.name() : primary.name(),
                status,
                venue,
                primary.live(),
                scores,
                primary.state(),
                matchType,
                teams,
                startUtc,
                startIst
        );
    }

    private static String matchKey(Match m) {
        if (m.id() != null && !m.id().isEmpty()) {
            return m.id();
        }
        return m.name() + "|" + (m.startTimeUtc() == null ? "" : m.startTimeUtc());
    }

    private static List<Match> capAndSort(List<Match> all, String state) {
        Comparator<Match> timeAsc = Comparator
                .comparing((Match m) -> parseInstantOrNull(m.startTimeUtc()), Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Match::name, String.CASE_INSENSITIVE_ORDER);
        Comparator<Match> timeDesc = Comparator
                .comparing((Match m) -> parseInstantOrNull(m.startTimeUtc()), Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Match::name, String.CASE_INSENSITIVE_ORDER);

        Comparator<Match> comparator = "UPCOMING".equals(state) ? timeAsc : timeDesc;
        return all.stream()
                .filter(m -> state.equals(m.state()))
                .sorted(comparator)
                .limit(MAX_PER_STATE)
                .toList();
    }

    private static String resolveState(
            boolean matchStarted,
            boolean matchEnded,
            String status,
            boolean noScores,
            Instant startInstant,
            Instant now
    ) {
        if (matchEnded) {
            return "RESULT";
        }
        boolean unstartedStatus = looksUnstarted(status);
        boolean staleWithoutScores = noScores
                && startInstant != null
                && Duration.between(startInstant, now).compareTo(UNSTARTED_STALE_AFTER) > 0;

        if (unstartedStatus) {
            return staleWithoutScores ? null : "UPCOMING";
        }
        if (matchStarted) {
            return staleWithoutScores ? null : "LIVE";
        }
        return staleWithoutScores ? null : "UPCOMING";
    }

    private static boolean looksUnstarted(String status) {
        if (status == null || status.isBlank()) {
            return false;
        }
        String s = status.toLowerCase(Locale.ROOT);
        return s.contains("match starts at")
                || s.contains("match not started")
                || s.contains("not started")
                || s.contains("yet to start")
                || s.startsWith("starts at ");
    }

    private static List<String> extractTeams(JsonNode item) {
        List<String> teams = new ArrayList<>();
        JsonNode teamsNode = item.path("teams");
        if (teamsNode.isArray()) {
            for (JsonNode t : teamsNode) {
                String name = t.asString("").trim();
                if (!name.isEmpty()) {
                    teams.add(name);
                }
            }
        }
        if (teams.isEmpty()) {
            JsonNode infoNode = item.path("teamInfo");
            if (infoNode.isArray()) {
                for (JsonNode ti : infoNode) {
                    String name = ti.path("name").asString("").trim();
                    if (!name.isEmpty()) {
                        teams.add(name);
                    }
                }
            }
        }
        return List.copyOf(teams);
    }

    static String normalizeUtcIso(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            if (trimmed.endsWith("Z") || trimmed.matches(".*[+-]\\d{2}:?\\d{2}$")) {
                return OffsetDateTime.parse(trimmed).toInstant().toString();
            }
            LocalDateTime ldt = LocalDateTime.parse(trimmed);
            return ldt.toInstant(ZoneOffset.UTC).toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    static String formatIst(String utcIso) {
        Instant instant = parseInstantOrNull(utcIso);
        if (instant == null) {
            return null;
        }
        return IST_FORMATTER.format(instant.atZone(IST));
    }

    private static Instant parseInstantOrNull(String utcIso) {
        if (utcIso == null || utcIso.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(utcIso);
        } catch (Exception ignored) {
            return null;
        }
    }
}
