package com.krikbuzz.live.external;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExternalMatchServiceTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        MutableClock(Instant initial) {
            this(initial, ZoneOffset.UTC);
        }

        MutableClock(Instant initial, ZoneId zone) {
            this.current = new AtomicReference<>(initial);
            this.zone = zone;
        }

        void advance(Duration duration) {
            current.updateAndGet(t -> t.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(current.get(), zone);
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    @Test
    void readsScoresAndLiveState() {
        var root = mapper.readTree("""
                {"data":[{"id":"1","name":"A vs B","matchStarted":true,"matchEnded":false,
                  "score":[{"r":120,"w":3,"o":14.2,"inning":"A Inning 1"}]}]}""");

        var match = ExternalMatchService.parse(root).get(0);

        assertTrue(match.live());
        assertEquals("LIVE", match.state());
        assertEquals(120, match.scores().get(0).runs());
    }

    @Test
    void makesNoCallWithoutKey() {
        AtomicInteger calls = new AtomicInteger();
        var service = new ExternalMatchService(
                "",
                mapper,
                Clock.systemUTC(),
                Duration.ofMinutes(40),
                90,
                uri -> {
                    calls.incrementAndGet();
                    return new ExternalMatchService.ApiResponse(200, "{}");
                }
        );

        var feed = service.currentMatches();

        assertFalse(feed.configured());
        assertTrue(feed.matches().isEmpty());
        assertTrue(feed.live().isEmpty());
        assertTrue(feed.upcoming().isEmpty());
        assertTrue(feed.results().isEmpty());
        assertEquals(0, calls.get());
    }

    @Test
    void classifiesUpcomingLiveAndResultsAndConvertsIstTime() {
        var root = mapper.readTree("""
                {"data":[
                  {"id":"u1","name":"India vs England, 1st T20I","matchType":"T20","status":"Match not started",
                   "venue":"Wankhede Stadium, Mumbai","dateTimeGMT":"2026-12-26T14:00:00",
                   "teams":["India","England"],"matchStarted":false,"matchEnded":false},
                  {"id":"r1","name":"Australia vs South Africa, 2nd ODI","matchType":"odi","status":"Australia won by 4 wickets",
                   "venue":"MCG, Melbourne","dateTimeGMT":"2026-12-24T03:30:00Z",
                   "teamInfo":[{"name":"Australia"},{"name":"South Africa"}],
                   "matchStarted":true,"matchEnded":true,
                   "score":[{"r":251,"w":6,"o":48.4,"inning":"Australia Inning 1"}]},
                  {"id":"ab1","name":"Rain Match","status":"No result (abandoned)",
                   "matchStarted":false,"matchEnded":true}
                ]}""");

        var parsed = ExternalMatchService.parse(root);
        assertEquals(3, parsed.size());

        var upcoming = parsed.get(0);
        assertEquals("UPCOMING", upcoming.state());
        assertFalse(upcoming.live());
        assertEquals("t20", upcoming.matchType());
        assertEquals(List.of("India", "England"), upcoming.teams());
        assertEquals("Wankhede Stadium, Mumbai", upcoming.venue());
        assertEquals("2026-12-26T14:00:00Z", upcoming.startTimeUtc());
        assertEquals("26 Dec 2026, 7:30 PM IST", upcoming.startTimeIst());

        var result = parsed.get(1);
        assertEquals("RESULT", result.state());
        assertFalse(result.live());
        assertEquals(List.of("Australia", "South Africa"), result.teams());
        assertEquals("2026-12-24T03:30:00Z", result.startTimeUtc());
        assertEquals("24 Dec 2026, 9:00 AM IST", result.startTimeIst());

        var abandoned = parsed.get(2);
        assertEquals("RESULT", abandoned.state());
        assertNull(abandoned.startTimeUtc());
        assertNull(abandoned.startTimeIst());
    }

    @Test
    void mergesDeduplicatesCachesAndNeverExposesApiKey() throws Exception {
        String secretKey = "SUPER-SECRET-CRICKET-KEY-999";
        MutableClock clock = new MutableClock(Instant.parse("2026-12-25T10:00:00Z"));
        List<String> requestedPaths = new ArrayList<>();

        var service = new ExternalMatchService(
                secretKey,
                mapper,
                clock,
                Duration.ofMinutes(40),
                90,
                uri -> {
                    requestedPaths.add(uri.getPath());
                    if (uri.getPath().endsWith("/currentMatches")) {
                        return new ExternalMatchService.ApiResponse(200, """
                                {"status":"success","info":{"hitsToday":4,"hitsLimit":100},"data":[
                                  {"id":"m-live","name":"Team X vs Team Y","status":"Team X need 20 runs","venue":"",
                                   "dateTimeGMT":"2026-12-25T09:00:00","matchStarted":true,"matchEnded":false,
                                   "score":[{"r":145,"w":4,"o":17.3,"inning":"Team X Inning 1"}]}
                                ]}""");
                    }
                    return new ExternalMatchService.ApiResponse(200, """
                            {"status":"success","info":{"hitsToday":5,"hitsLimit":100},"data":[
                              {"id":"m-live","name":"Team X vs Team Y","status":"Live",
                               "venue":"Eden Gardens, Kolkata","teams":["Team X","Team Y"],
                               "dateTimeGMT":"2026-12-25T09:00:00","matchStarted":true,"matchEnded":false},
                              {"id":"m-up-late","name":"Late Match","dateTimeGMT":"2026-12-27T14:00:00",
                               "venue":"Lord's","teams":["ENG","NZ"],"matchStarted":false,"matchEnded":false},
                              {"id":"m-up-early","name":"Early Match","dateTimeGMT":"2026-12-26T08:00:00",
                               "venue":"SCG","teams":["AUS","PAK"],"matchStarted":false,"matchEnded":false},
                              {"id":"m-res","name":"Done Match","status":"Home won by 5 wickets",
                               "dateTimeGMT":"2026-12-24T12:00:00","teams":["IND","SL"],
                               "matchStarted":true,"matchEnded":true}
                            ]}""");
                }
        );

        var first = service.currentMatches();
        var second = service.currentMatches();

        assertEquals(2, requestedPaths.size());
        assertEquals(List.of("/v1/currentMatches", "/v1/matches"), requestedPaths);
        assertTrue(first.configured());
        assertFalse(first.stale());
        assertNull(first.error());
        assertEquals(40, first.cacheMinutes());
        assertEquals(1, first.live().size());
        assertEquals("Eden Gardens, Kolkata", first.live().get(0).venue());
        assertEquals(145, first.live().get(0).scores().get(0).runs());
        assertEquals(List.of("Team X", "Team Y"), first.live().get(0).teams());
        assertEquals(2, first.upcoming().size());
        assertEquals("m-up-early", first.upcoming().get(0).id());
        assertEquals("m-up-late", first.upcoming().get(1).id());
        assertEquals(1, first.results().size());
        assertEquals(4, first.matches().size());
        assertEquals(first.updatedAt(), second.updatedAt());

        String serialized = mapper.writeValueAsString(first);
        assertFalse(serialized.contains(secretKey));
        assertFalse(serialized.contains("apikey"));
    }

    @Test
    void enforcesDailyQuotaLimitAndRollsOverNextUtcDay() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-25T23:00:00Z"));
        AtomicInteger calls = new AtomicInteger();

        var service = new ExternalMatchService(
                "secret-key",
                mapper,
                clock,
                Duration.ofMinutes(40),
                90,
                uri -> {
                    calls.incrementAndGet();
                    return new ExternalMatchService.ApiResponse(200, """
                            {"status":"success","info":{"hitsToday":96,"hitsLimit":100},"data":[
                              {"id":"m1","name":"A vs B","status":"Done","matchStarted":true,"matchEnded":true}
                            ]}""");
                }
        );

        // First call succeeds (currentMatches), sees hitsToday=96 >= 95 cap, skips second call (matches).
        var first = service.currentMatches();
        assertEquals(1, calls.get());
        assertEquals(1, first.results().size());
        assertTrue(first.stale());
        assertNotNull(first.error());

        // Advancing past cache TTL on the same UTC day must NOT make another upstream call.
        clock.advance(Duration.ofMinutes(45));
        var blocked = service.currentMatches();
        assertEquals(1, calls.get());
        assertTrue(blocked.stale());
        assertTrue(blocked.error().toLowerCase().contains("quota"));
        assertEquals(1, blocked.results().size());

        // After UTC midnight, counter resets and fetching resumes.
        clock.advance(Duration.ofHours(2));
        service.currentMatches();
        assertTrue(calls.get() > 1);
    }

    @Test
    void returnsClearErrorAndPreservesStaleCacheWithoutLeakingKey() {
        String secretKey = "DO-NOT-LEAK-THIS-KEY";
        MutableClock clock = new MutableClock(Instant.parse("2026-12-25T10:00:00Z"));
        AtomicInteger calls = new AtomicInteger();

        var service = new ExternalMatchService(
                secretKey,
                mapper,
                clock,
                Duration.ofMinutes(40),
                90,
                uri -> {
                    int n = calls.incrementAndGet();
                    if (n <= 2) {
                        throw new RuntimeException("failed calling " + uri);
                    }
                    if (n <= 4) {
                        return new ExternalMatchService.ApiResponse(200, """
                                {"status":"success","info":{"hitsToday":2,"hitsLimit":100},"data":[
                                  {"id":"cached1","name":"Cached Match","status":"Live",
                                   "matchStarted":true,"matchEnded":false}
                                ]}""");
                    }
                    return new ExternalMatchService.ApiResponse(503, "{\"status\":\"failure\"}");
                }
        );

        // Initial outage: empty lists, clear error, no key leaked, cached for TTL.
        var initial = service.currentMatches();
        assertTrue(initial.configured());
        assertFalse(initial.stale());
        assertTrue(initial.matches().isEmpty());
        assertNotNull(initial.error());
        assertFalse(initial.error().contains(secretKey));
        assertEquals(2, calls.get());

        // Repeated request before TTL does not hammer provider.
        service.currentMatches();
        assertEquals(2, calls.get());

        // After TTL, provider recovers.
        clock.advance(Duration.ofMinutes(41));
        var healthy = service.currentMatches();
        assertEquals(4, calls.get());
        assertFalse(healthy.stale());
        assertNull(healthy.error());
        assertEquals(1, healthy.live().size());

        // Next TTL refresh fails: keeps cached match and marks stale=true.
        clock.advance(Duration.ofMinutes(41));
        var stale = service.currentMatches();
        assertEquals(6, calls.get());
        assertTrue(stale.stale());
        assertNotNull(stale.error());
        assertEquals(1, stale.live().size());
        assertEquals("cached1", stale.live().get(0).id());
    }

    @Test
    void excludesStaleOrUnstartedMatchesFromLive() {
        Instant now = Instant.parse("2026-12-26T05:00:00Z");
        var root = mapper.readTree("""
                {"data":[
                  {"id":"stale-tbc","name":"Tbc vs Tbc, 3rd Place Play-off",
                   "status":"Match starts at Dec 21, 02:30 GMT",
                   "venue":"Terdthai Cricket Ground, Bangkok",
                   "dateTimeGMT":"2026-12-21T02:30:00",
                   "teams":["Tbc","Tbc"],"matchStarted":true,"matchEnded":false,"score":[]},
                  {"id":"stale-no-status","name":"Old Ghost Match",
                   "status":"",
                   "dateTimeGMT":"2026-12-20T10:00:00",
                   "teams":["Old A","Old B"],"matchStarted":true,"matchEnded":false,"score":[]},
                  {"id":"unstarted-today","name":"IND vs AUS, 1st T20I",
                   "status":"Match starts at Dec 26, 14:00 GMT",
                   "dateTimeGMT":"2026-12-26T14:00:00",
                   "teams":["India","Australia"],"matchStarted":true,"matchEnded":false,"score":[]},
                  {"id":"real-live-test","name":"ENG vs NZ, 2nd Test",
                   "status":"Day 3: Tea - England lead by 85 runs",
                   "dateTimeGMT":"2026-12-24T04:00:00",
                   "teams":["England","New Zealand"],"matchStarted":true,"matchEnded":false,
                   "score":[{"r":310,"w":6,"o":82.0,"inning":"England Inning 1"}]}
                ]}""");

        var parsed = ExternalMatchService.parse(root, now);

        // Both stale fixtures are dropped; unstarted future fixture becomes UPCOMING; real Test with score stays LIVE.
        assertEquals(2, parsed.size());
        assertEquals("unstarted-today", parsed.get(0).id());
        assertEquals("UPCOMING", parsed.get(0).state());
        assertFalse(parsed.get(0).live());

        assertEquals("real-live-test", parsed.get(1).id());
        assertEquals("LIVE", parsed.get(1).state());
        assertTrue(parsed.get(1).live());
    }
}
