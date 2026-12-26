package com.krikbuzz.live.ai;

import com.krikbuzz.live.match.BallEntity;
import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.match.MatchDtos.BallDto;
import com.krikbuzz.live.match.MatchDtos.BatterStatDto;
import com.krikbuzz.live.match.MatchDtos.BowlerStatDto;
import com.krikbuzz.live.match.MatchDtos.ScorecardDto;
import com.krikbuzz.live.match.MatchEntity;
import com.krikbuzz.live.match.ScorecardCalculator;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Computes all answers for Ask the Match and Innings Summary strictly from stored balls
 * of the current runId. Zero LLM math is ever trusted.
 */
public final class MatchStatsQueryService {

    public enum QueryType {
        TOP_SCORER,
        BATTER_RUNS,
        BOWLER_FIGURES,
        SCORE,
        RUN_RATE,
        WICKETS,
        EXTRAS,
        FOURS,
        SIXES,
        LAST_OVER,
        TARGET,
        UNSUPPORTED
    }

    public record QueryResult(
            QueryType queryType,
            String templateAnswer,
            Map<String, Object> facts,
            Set<String> allowedNumbers,
            Set<String> allowedNames,
            Set<String> requiredNames,
            boolean useTemplateOnly
    ) {
        public QueryResult(
                QueryType queryType,
                String templateAnswer,
                Map<String, Object> facts,
                Set<String> allowedNumbers,
                Set<String> allowedNames,
                Set<String> requiredNames
        ) {
            this(queryType, templateAnswer, facts, allowedNumbers, allowedNames, requiredNames, false);
        }
    }

    public record InningsStatsResult(
            int innings,
            String battingTeam,
            int runs,
            int wickets,
            String oversDisplay,
            List<String> templateHighlights,
            Map<String, Object> facts,
            Set<String> allowedNumbers,
            Set<String> allowedNames,
            Map<String, Object> verifierFacts
    ) {
        public InningsStatsResult(
                int innings,
                String battingTeam,
                int runs,
                int wickets,
                String oversDisplay,
                List<String> templateHighlights,
                Map<String, Object> facts,
                Set<String> allowedNumbers,
                Set<String> allowedNames
        ) {
            this(innings, battingTeam, runs, wickets, oversDisplay, templateHighlights, facts, allowedNumbers, allowedNames, facts);
        }
    }

    private MatchStatsQueryService() {
    }

    public static QueryResult execute(
            QueryType type,
            String requestedPlayer,
            MatchEntity match,
            List<BallEntity> currentRunBalls
    ) {
        if (type == QueryType.UNSUPPORTED) {
            return new QueryResult(
                    type,
                    "I can only answer questions about the current match data: score, run rate, wickets, extras, fours, sixes, last over, target, top scorer, batter runs, and bowler figures.",
                    Map.of(), Set.of(), Set.of(), Set.of()
            );
        }

        if (currentRunBalls.isEmpty()) {
            return new QueryResult(
                    type,
                    "No balls have been bowled yet in the current run of " + match.getTitle() + ".",
                    Map.of("match", match.getTitle()), Set.of("0"), Set.of(), Set.of()
            );
        }

        ScorecardDto sc = ScorecardCalculator.calculate(match, currentRunBalls);
        String battingTeam = sc.innings() == 1 ? match.getTeamA() : match.getTeamB();
        String bowlingTeam = sc.innings() == 1 ? match.getTeamB() : match.getTeamA();

        return switch (type) {
            case SCORE -> {
                String ans = "%s are %d/%d in %s overs (innings %d).".formatted(
                        battingTeam, sc.runs(), sc.wickets(), sc.overs(), sc.innings());
                yield new QueryResult(type, ans,
                        Map.of("team", battingTeam, "runs", sc.runs(), "wickets", sc.wickets(),
                                "overs", sc.overs(), "innings", sc.innings()),
                        uniqueSet(String.valueOf(sc.runs()), String.valueOf(sc.wickets()),
                                sc.overs(), String.valueOf(sc.innings())),
                        uniqueSet(battingTeam), Set.of());
            }
            case RUN_RATE -> {
                String rr = String.format(Locale.ROOT, "%.2f", sc.runRate());
                String ans = "Current run rate is %s (%d/%d in %s overs).".formatted(
                        rr, sc.runs(), sc.wickets(), sc.overs());
                yield new QueryResult(type, ans,
                        Map.of("runRate", rr, "runs", sc.runs(), "wickets", sc.wickets(), "overs", sc.overs()),
                        uniqueSet(rr, String.valueOf(sc.runs()), String.valueOf(sc.wickets()), sc.overs()),
                        uniqueSet(battingTeam), Set.of());
            }
            case WICKETS -> {
                String ans = "%s have lost %d wicket%s in %s overs.".formatted(
                        battingTeam, sc.wickets(), sc.wickets() == 1 ? "" : "s", sc.overs());
                yield new QueryResult(type, ans,
                        Map.of("team", battingTeam, "wickets", sc.wickets(), "overs", sc.overs()),
                        uniqueSet(String.valueOf(sc.wickets()), sc.overs()),
                        uniqueSet(battingTeam), Set.of());
            }
            case EXTRAS -> {
                var e = sc.extras();
                String ans = "Extras total %d (wides: %d, no-balls: %d, byes: %d, leg-byes: %d).".formatted(
                        e.total(), e.wides(), e.noBalls(), e.byes(), e.legByes());
                yield new QueryResult(type, ans,
                        Map.of("total", e.total(), "wides", e.wides(), "noBalls", e.noBalls(),
                                "byes", e.byes(), "legByes", e.legByes()),
                        uniqueSet(String.valueOf(e.total()), String.valueOf(e.wides()),
                                String.valueOf(e.noBalls()), String.valueOf(e.byes()), String.valueOf(e.legByes())),
                        Set.of(), Set.of());
            }
            case FOURS -> {
                long fours = activeBalls(currentRunBalls, sc.innings()).stream()
                        .filter(b -> b.getExtraType() == ExtraType.NONE || b.getExtraType() == ExtraType.NO_BALL)
                        .filter(b -> b.getRunsBat() == 4).count();
                String ans = "%d four%s %s been hit so far in the %s innings.".formatted(
                        fours, fours == 1 ? "" : "s", fours == 1 ? "has" : "have", ordinalInnings(sc.innings()));
                yield new QueryResult(type, ans,
                        Map.of("fours", fours, "innings", sc.innings()),
                        uniqueSet(String.valueOf(fours), String.valueOf(sc.innings())),
                        uniqueSet(battingTeam), Set.of(), true);
            }
            case SIXES -> {
                long sixes = activeBalls(currentRunBalls, sc.innings()).stream()
                        .filter(b -> b.getExtraType() == ExtraType.NONE || b.getExtraType() == ExtraType.NO_BALL)
                        .filter(b -> b.getRunsBat() == 6).count();
                String ans = "%d six%s %s been hit so far in the %s innings.".formatted(
                        sixes, sixes == 1 ? "" : "es", sixes == 1 ? "has" : "have", ordinalInnings(sc.innings()));
                yield new QueryResult(type, ans,
                        Map.of("sixes", sixes, "innings", sc.innings()),
                        uniqueSet(String.valueOf(sixes), String.valueOf(sc.innings())),
                        uniqueSet(battingTeam), Set.of(), true);
            }
            case TARGET -> {
                if (sc.target() == null) {
                    String ans = "No target is set yet because the 1st innings is still in progress (%d/%d in %s overs)."
                            .formatted(sc.runs(), sc.wickets(), sc.overs());
                    yield new QueryResult(type, ans,
                            Map.of("innings", 1, "runs", sc.runs(), "wickets", sc.wickets(), "overs", sc.overs()),
                            uniqueSet("1", String.valueOf(sc.runs()), String.valueOf(sc.wickets()), sc.overs()),
                            uniqueSet(battingTeam), Set.of(), true);
                }
                String ans = "The target is %d; %s need %d more run%s.".formatted(
                        sc.target(), battingTeam, sc.requiredRuns(), sc.requiredRuns() == 1 ? "" : "s");
                yield new QueryResult(type, ans,
                        Map.of("target", sc.target(), "requiredRuns", sc.requiredRuns(), "team", battingTeam),
                        uniqueSet(String.valueOf(sc.target()), String.valueOf(sc.requiredRuns())),
                        uniqueSet(battingTeam), Set.of());
            }
            case LAST_OVER -> {
                List<BallEntity> innBalls = activeBalls(currentRunBalls, sc.innings());
                Map<Integer, List<BallEntity>> byOver = new LinkedHashMap<>();
                for (BallEntity b : innBalls) {
                    byOver.computeIfAbsent(b.getOverNum(), k -> new ArrayList<>()).add(b);
                }
                Integer completedOverNum = null;
                for (Map.Entry<Integer, List<BallEntity>> entry : byOver.entrySet()) {
                    long legalCount = entry.getValue().stream().filter(BallEntity::isLegal).count();
                    if (legalCount >= 6) {
                        completedOverNum = entry.getKey();
                    }
                }
                boolean completed = completedOverNum != null;
                int chosenOver = completed ? completedOverNum : innBalls.get(innBalls.size() - 1).getOverNum();
                List<BallEntity> overBalls = byOver.get(chosenOver);
                int overTeamRuns = overBalls.stream().mapToInt(b -> b.getRunsBat() + b.getExtras()).sum();
                long overWickets = overBalls.stream().filter(BallEntity::isWicket).count();
                long legalCount = overBalls.stream().filter(BallEntity::isLegal).count();
                String bowler = overBalls.get(0).getBowler();
                String ans = completed
                        ? "Last completed over (Over %d, bowled by %s): %d team %s and %d wicket%s.".formatted(
                                chosenOver, bowler, overTeamRuns, plural(overTeamRuns, "run", "runs"),
                                overWickets, overWickets == 1 ? "" : "s")
                        : "Current over in progress (Over %d, bowled by %s, %d legal %s): %d team %s and %d wicket%s.".formatted(
                                chosenOver, bowler, legalCount, plural(legalCount, "ball", "balls"),
                                overTeamRuns, plural(overTeamRuns, "run", "runs"),
                                overWickets, overWickets == 1 ? "" : "s");
                Map<String, Object> facts = completed
                        ? Map.of("over", chosenOver, "completed", true, "bowler", bowler,
                                "teamRuns", overTeamRuns, "wickets", overWickets)
                        : Map.of("over", chosenOver, "completed", false, "legalBalls", legalCount,
                                "bowler", bowler, "teamRuns", overTeamRuns, "wickets", overWickets);
                Set<String> allowed = completed
                        ? uniqueSet(String.valueOf(chosenOver), String.valueOf(overTeamRuns), String.valueOf(overWickets))
                        : uniqueSet(String.valueOf(chosenOver), String.valueOf(legalCount),
                                String.valueOf(overTeamRuns), String.valueOf(overWickets));
                yield new QueryResult(type, ans, facts, allowed,
                        uniqueSet(bowler), uniqueSet(bowler), true);
            }
            case TOP_SCORER -> {
                // Highest runs first, then fewest balls faced, then name for deterministic tie-break.
                BatterStatDto top = sc.batters().stream()
                        .min(Comparator.comparingInt(BatterStatDto::runs).reversed()
                                .thenComparingInt(BatterStatDto::ballsFaced)
                                .thenComparing(BatterStatDto::name))
                        .orElse(null);
                if (top == null) {
                    yield new QueryResult(type, "No batter data is available yet.", Map.of(), Set.of(), Set.of(), Set.of());
                }
                String ans = "Top scorer in innings %d is %s with %d %s off %d %s (%d %s, %d %s).".formatted(
                        sc.innings(), top.name(),
                        top.runs(), plural(top.runs(), "run", "runs"),
                        top.ballsFaced(), plural(top.ballsFaced(), "ball", "balls"),
                        top.fours(), plural(top.fours(), "four", "fours"),
                        top.sixes(), plural(top.sixes(), "six", "sixes"));
                yield new QueryResult(type, ans,
                        Map.of("player", top.name(), "runs", top.runs(), "ballsFaced", top.ballsFaced(),
                                "fours", top.fours(), "sixes", top.sixes(), "innings", sc.innings()),
                        uniqueSet(String.valueOf(top.runs()), String.valueOf(top.ballsFaced()),
                                String.valueOf(top.fours()), String.valueOf(top.sixes()),
                                String.valueOf(sc.innings())),
                        uniqueSet(top.name()), uniqueSet(top.name()));
            }
            case BATTER_RUNS -> {
                BatterStatDto b = findBatter(currentRunBalls, requestedPlayer);
                if (b == null) {
                    yield new QueryResult(QueryType.UNSUPPORTED,
                            "I could not find stored batting stats for that player in the current run.",
                            Map.of(), Set.of(), Set.of(), Set.of());
                }
                String ans = "%s has scored %d %s off %d %s (%d %s, %d %s).".formatted(
                        b.name(),
                        b.runs(), plural(b.runs(), "run", "runs"),
                        b.ballsFaced(), plural(b.ballsFaced(), "ball", "balls"),
                        b.fours(), plural(b.fours(), "four", "fours"),
                        b.sixes(), plural(b.sixes(), "six", "sixes"));
                yield new QueryResult(type, ans,
                        Map.of("player", b.name(), "runs", b.runs(), "ballsFaced", b.ballsFaced(),
                                "fours", b.fours(), "sixes", b.sixes()),
                        uniqueSet(String.valueOf(b.runs()), String.valueOf(b.ballsFaced()),
                                String.valueOf(b.fours()), String.valueOf(b.sixes())),
                        uniqueSet(b.name()), uniqueSet(b.name()));
            }
            case BOWLER_FIGURES -> {
                BowlerStatDto bw = findBowler(currentRunBalls, requestedPlayer);
                if (bw == null) {
                    yield new QueryResult(QueryType.UNSUPPORTED,
                            "I could not find stored bowling figures for that player in the current run.",
                            Map.of(), Set.of(), Set.of(), Set.of());
                }
                String ans = "%s has figures of %d/%d in %s overs (economy %.2f).".formatted(
                        bw.name(), bw.wickets(), bw.runsConceded(), bw.overs(), bw.economy());
                String econ = String.format(Locale.ROOT, "%.2f", bw.economy());
                yield new QueryResult(type, ans,
                        Map.of("bowler", bw.name(), "wickets", bw.wickets(), "runsConceded", bw.runsConceded(),
                                "overs", bw.overs(), "economy", econ),
                        uniqueSet(String.valueOf(bw.wickets()), String.valueOf(bw.runsConceded()), bw.overs(), econ),
                        uniqueSet(bw.name(), bowlingTeam), uniqueSet(bw.name()));
            }
            case UNSUPPORTED -> throw new IllegalStateException("Handled above");
        };
    }

    public static InningsStatsResult computeInningsSummaryStats(
            MatchEntity match,
            int innings,
            List<BallEntity> inningsBalls
    ) {
        String battingTeam = innings == 1 ? match.getTeamA() : match.getTeamB();
        String bowlingTeam = innings == 1 ? match.getTeamB() : match.getTeamA();

        int runs = 0;
        int wickets = 0;
        int legal = 0;
        int extras = 0;
        Map<String, int[]> batters = new LinkedHashMap<>(); // [runs, balls, fours, sixes]
        Map<String, int[]> bowlers = new LinkedHashMap<>(); // [legal, runsConceded, wickets]

        for (BallEntity b : inningsBalls) {
            int total = b.getRunsBat() + b.getExtras();
            runs += total;
            extras += b.getExtras();
            if (b.isWicket()) wickets++;
            if (b.isLegal()) legal++;

            int[] ba = batters.computeIfAbsent(b.getBatter(), k -> new int[4]);
            if (b.getExtraType() != ExtraType.WIDE) ba[1]++;
            if (b.getExtraType() == ExtraType.NONE || b.getExtraType() == ExtraType.NO_BALL) {
                ba[0] += b.getRunsBat();
                if (b.getRunsBat() == 4) ba[2]++;
                if (b.getRunsBat() == 6) ba[3]++;
            }

            int[] bw = bowlers.computeIfAbsent(b.getBowler(), k -> new int[3]);
            if (b.isLegal()) bw[0]++;
            if (b.getExtraType() == ExtraType.WIDE || b.getExtraType() == ExtraType.NO_BALL) {
                bw[1] += total;
            } else if (b.getExtraType() == ExtraType.NONE) {
                bw[1] += b.getRunsBat();
            }
            if (b.isWicket()) bw[2]++;
        }

        String oversDisplay = ScorecardCalculator.formatOvers(legal);
        String rr = String.format(Locale.ROOT, "%.2f", ScorecardCalculator.computeRate(runs, legal));

        Set<String> allowedNumbers = uniqueSet(
                String.valueOf(innings), String.valueOf(runs), String.valueOf(wickets),
                oversDisplay, rr, String.valueOf(extras)
        );
        Set<String> allowedNames = uniqueSet(battingTeam, bowlingTeam);

        List<String> highlights = new ArrayList<>();
        highlights.add("%s posted %d/%d in %s overs (RR %s).".formatted(
                battingTeam, runs, wickets, oversDisplay, rr));

        Map.Entry<String, int[]> topBat = batters.entrySet().stream()
                .min(Comparator.<Map.Entry<String, int[]>>comparingInt(e -> e.getValue()[0]).reversed()
                        .thenComparingInt(e -> e.getValue()[1])
                        .thenComparing(Map.Entry::getKey))
                .orElse(null);
        if (topBat != null) {
            int[] v = topBat.getValue();
            allowedNames.add(topBat.getKey());
            allowedNumbers.addAll(uniqueSet(
                    String.valueOf(v[0]), String.valueOf(v[1]), String.valueOf(v[2]), String.valueOf(v[3])));
            highlights.add("Top scorer: %s made %d off %d %s (%d %s, %d %s).".formatted(
                    topBat.getKey(), v[0], v[1], plural(v[1], "ball", "balls"),
                    v[2], plural(v[2], "four", "fours"),
                    v[3], plural(v[3], "six", "sixes")));
        } else {
            highlights.add("No batting performances recorded.");
        }

        Map.Entry<String, int[]> topBowl = bowlers.entrySet().stream()
                .min(Comparator.<Map.Entry<String, int[]>>comparingInt(e -> e.getValue()[2]).reversed()
                        .thenComparingInt(e -> e.getValue()[1])
                        .thenComparing(Map.Entry::getKey))
                .orElse(null);
        if (topBowl != null) {
            int[] v = topBowl.getValue();
            String bOvers = ScorecardCalculator.formatOvers(v[0]);
            allowedNames.add(topBowl.getKey());
            allowedNumbers.addAll(uniqueSet(String.valueOf(v[2]), String.valueOf(v[1]), bOvers));
            highlights.add("Best bowling: %s took %d/%d in %s overs (%d %s conceded).".formatted(
                    topBowl.getKey(), v[2], v[1], bOvers, extras, plural(extras, "extra", "extras")));
        } else {
            highlights.add("Extras conceded: %d.".formatted(extras));
        }

        Map<String, Object> facts = Map.of(
                "innings", innings, "battingTeam", battingTeam, "runs", runs, "wickets", wickets,
                "overs", oversDisplay, "runRate", rr, "extras", extras, "highlights", highlights
        );
        Map<String, Object> verifierFacts = new LinkedHashMap<>(facts);
        if (topBat != null) {
            int[] v = topBat.getValue();
            verifierFacts.put("topBatterRuns", v[0]);
            verifierFacts.put("topBatterBalls", v[1]);
            verifierFacts.put("topBatterFours", v[2]);
            verifierFacts.put("topBatterSixes", v[3]);
        }
        if (topBowl != null) {
            int[] v = topBowl.getValue();
            verifierFacts.put("topBowlerWickets", v[2]);
            verifierFacts.put("topBowlerRunsConceded", v[1]);
            verifierFacts.put("topBowlerOvers", ScorecardCalculator.formatOvers(v[0]));
        }
        return new InningsStatsResult(innings, battingTeam, runs, wickets, oversDisplay, highlights,
                facts, allowedNumbers, allowedNames, Map.copyOf(verifierFacts));
    }

    public static Set<String> ballAllowedNumbers(BallDto b) {
        int total = b.runsBat() + b.extras();
        return uniqueSet(
                String.valueOf(b.innings()),
                String.valueOf(b.over()),
                String.valueOf(b.ballInOver()),
                b.over() + "." + b.ballInOver(),
                String.valueOf(b.runsBat()),
                String.valueOf(b.extras()),
                String.valueOf(total)
        );
    }

    public static Map<String, Object> ballFacts(BallDto b) {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("innings", b.innings());
        facts.put("over", b.over());
        facts.put("ballInOver", b.ballInOver());
        facts.put("overBall", b.over() + "." + b.ballInOver());
        facts.put("runsBat", b.runsBat());
        facts.put("extras", b.extras());
        facts.put("extraType", b.extraType() == null ? "NONE" : b.extraType());
        facts.put("total", b.runsBat() + b.extras());
        facts.put("wicket", b.wicket());
        facts.put("batter", b.batter());
        facts.put("bowler", b.bowler());
        facts.put("nonStriker", b.nonStriker());
        return Map.copyOf(facts);
    }

    private static String plural(long count, String singular, String plural) {
        return count == 1 ? singular : plural;
    }

    private static String ordinalInnings(int innings) {
        return innings == 1 ? "1st" : innings == 2 ? "2nd" : innings + "th";
    }

    private static Set<String> uniqueSet(String... values) {
        Set<String> set = new LinkedHashSet<>();
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                set.add(v);
            }
        }
        return set;
    }

    private static List<BallEntity> activeBalls(List<BallEntity> runBalls, int activeInnings) {
        return runBalls.stream().filter(b -> b.getInnings() == activeInnings).toList();
    }

    private static BatterStatDto findBatter(List<BallEntity> runBalls, String nameQuery) {
        if (nameQuery == null || nameQuery.isBlank()) return null;
        String q = nameQuery.trim().toLowerCase(Locale.ROOT);
        Map<String, int[]> acc = new LinkedHashMap<>();
        for (BallEntity b : runBalls) {
            int[] v = acc.computeIfAbsent(b.getBatter(), k -> new int[4]);
            if (b.getExtraType() != ExtraType.WIDE) v[1]++;
            if (b.getExtraType() == ExtraType.NONE || b.getExtraType() == ExtraType.NO_BALL) {
                v[0] += b.getRunsBat();
                if (b.getRunsBat() == 4) v[2]++;
                if (b.getRunsBat() == 6) v[3]++;
            }
        }
        return acc.entrySet().stream()
                .filter(e -> e.getKey().toLowerCase(Locale.ROOT).contains(q))
                .findFirst()
                .map(e -> {
                    int[] v = e.getValue();
                    double sr = v[1] == 0 ? 0.0 : (v[0] * 100.0) / v[1];
                    return new BatterStatDto(e.getKey(), v[0], v[1], v[2], v[3], sr, false, false);
                })
                .orElse(null);
    }

    private static BowlerStatDto findBowler(List<BallEntity> runBalls, String nameQuery) {
        if (nameQuery == null || nameQuery.isBlank()) return null;
        String q = nameQuery.trim().toLowerCase(Locale.ROOT);
        Map<String, int[]> acc = new LinkedHashMap<>();
        for (BallEntity b : runBalls) {
            int[] v = acc.computeIfAbsent(b.getBowler(), k -> new int[3]);
            if (b.isLegal()) v[0]++;
            if (b.getExtraType() == ExtraType.WIDE || b.getExtraType() == ExtraType.NO_BALL) {
                v[1] += b.getRunsBat() + b.getExtras();
            } else if (b.getExtraType() == ExtraType.NONE) {
                v[1] += b.getRunsBat();
            }
            if (b.isWicket()) v[2]++;
        }
        return acc.entrySet().stream()
                .filter(e -> e.getKey().toLowerCase(Locale.ROOT).contains(q))
                .findFirst()
                .map(e -> {
                    int[] v = e.getValue();
                    return new BowlerStatDto(
                            e.getKey(),
                            ScorecardCalculator.formatOvers(v[0]),
                            v[0], v[1], v[2],
                            ScorecardCalculator.computeRate(v[1], v[0])
                    );
                })
                .orElse(null);
    }
}
