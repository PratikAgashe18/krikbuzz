package com.krikbuzz.live.ai;

import com.krikbuzz.live.simulator.CricketEngine;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verifies LLM-generated cricket text strictly against computed facts so invented
 * numbers (digits, word-numbers, ordinals, pluralized milestones like "100s"),
 * correct numbers placed in the wrong stat slot, or wrong/hallucinated player
 * names are caught and replaced by templates.
 */
public final class FactVerifier {

    // Matches digits (including decimals) plus any immediately attached letter suffix (e.g., 4th, 100s, 5fer, 140kph).
    private static final Pattern NUMBER_TOKEN_PATTERN =
            Pattern.compile("(?<![\\d.])(\\d+(?:\\.\\d+)?)([a-zA-Z]*)");

    // Slash pairs such as team score (159/6) or bowling figures (2/29).
    private static final Pattern SLASH_PAIR_PATTERN =
            Pattern.compile("(?<![\\d.])(\\d+)/(\\d+)(?![\\d.])");

    // Dotted over notation such as 16.3 or 2.4.
    private static final Pattern DOTTED_OVER_PATTERN =
            Pattern.compile("(?<![\\d.])(\\d+\\.\\d+)(?![\\d.])");

    // Compound and special word-numbers checked before single words.
    private static final Pattern COMPOUND_TENS_PATTERN = Pattern.compile(
            "(?<![a-z])(twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)[-\\s]+"
                    + "(first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|one|two|three|four|five|six|seven|eight|nine)(?![a-z])"
    );
    private static final Pattern HUNDRED_COMPOUND_PATTERN = Pattern.compile(
            "(?<![a-z])(a|one|two|three|four|five|six|seven|eight|nine|ten)[-\\s]+hundred(?![a-z])"
    );
    private static final Pattern SPECIAL_CRICKET_TERM_PATTERN = Pattern.compile(
            "(?<![a-z])(double[-\\s]+century|half[-\\s]+century|half[-\\s]+dozen|hat[-\\s]+trick|five[-\\s]+for|five[-\\s]+fer|fifer|four[-\\s]+for|four[-\\s]+fer|century|ton|dozen)(?![a-z])"
    );
    private static final Pattern WORD_TOKEN_PATTERN = Pattern.compile("(?<![a-z])([a-z]+)(?![a-z])");

    private static final String NUM_WORD_ALT =
            "zero|nil|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety|hundred";
    private static final String NUM_EXPR_STR =
            "(?:\\d+(?:\\.\\d+)?|(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)[-\\s]+(?:one|two|three|four|five|six|seven|eight|nine)|" + NUM_WORD_ALT + ")";
    private static final String ORD_EXPR_STR =
            "(?:\\d+(?:st|nd|rd|th)|(?:twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)[-\\s]+(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth)|"
                    + "first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth|eleventh|twelfth|thirteenth|fourteenth|fifteenth|sixteenth|seventeenth|eighteenth|nineteenth|twentieth)";

    // Stat-slot binding patterns (digits or word-numbers).
    private static final Pattern SLOT_ORDINAL_NOUN = Pattern.compile(
            "(?<![a-z\\d])(" + ORD_EXPR_STR + ")\\s+(innings|overs?|balls?|deliver(?:y|ies)|wickets?|wkts?|runs?|fours?|sixes?|six|times?)(?![a-z])"
    );
    private static final Pattern SLOT_INNINGS_AFTER = Pattern.compile("(?<![a-z])innings\\s+(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_OVER_AFTER = Pattern.compile("(?<![a-z])over\\s+(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_BALL_AFTER = Pattern.compile("(?<![a-z])ball\\s+(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_OVERS_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+overs(?![a-z])");
    private static final Pattern SLOT_OVER_SINGULAR_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+over(?![a-z])");
    private static final Pattern SLOT_BALLS_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+balls?(?![a-z])");
    private static final Pattern SLOT_WICKETS_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+(?:wickets?|wkts?)(?![a-z])");
    private static final Pattern SLOT_FOURS_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+fours?(?![a-z])");
    private static final Pattern SLOT_SIXES_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+six(?:es)?(?![a-z])");
    private static final Pattern SLOT_WIDES_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+wides?(?![a-z])");
    private static final Pattern SLOT_WIDES_AFTER = Pattern.compile("(?<![a-z])wides?\\s*[:=]?\\s*(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_NO_BALLS_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+no[-\\s]+balls?(?![a-z])");
    private static final Pattern SLOT_NO_BALLS_AFTER = Pattern.compile("(?<![a-z])no[-\\s]+balls?\\s*[:=]?\\s*(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_LEG_BYES_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+leg[-\\s]+byes?(?![a-z])");
    private static final Pattern SLOT_LEG_BYES_AFTER = Pattern.compile("(?<![a-z])leg[-\\s]+byes?\\s*[:=]?\\s*(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_BYES_BEFORE = Pattern.compile("(?<!leg[-\\s])(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+byes?(?![a-z])");
    private static final Pattern SLOT_BYES_AFTER = Pattern.compile("(?<!leg[-\\s])(?<![a-z])byes?\\s*[:=]?\\s*(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_EXTRAS_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+extras?(?![a-z])");
    private static final Pattern SLOT_EXTRAS_AFTER = Pattern.compile(
            "(?<![a-z])extras?(?:\\s+(?:total|are|is|of))?\\s*[:=]?\\s*(" + NUM_EXPR_STR + ")(?!\\s*(?:wides?|no[-\\s]+balls?|leg[-\\s]+byes?|byes?))(?![\\d.a-z])"
    );
    private static final Pattern SLOT_RUN_RATE = Pattern.compile("(?<![a-z])(?:run\\s+rate|crr|rr)(?:\\s+(?:is|of))?\\s*[:=]?\\s*(\\d+(?:\\.\\d+)?)(?![\\d.])");
    private static final Pattern SLOT_ECONOMY = Pattern.compile("(?<![a-z])economy(?:\\s+(?:rate|is|of))?\\s*[:=]?\\s*(\\d+(?:\\.\\d+)?)(?![\\d.])");
    private static final Pattern SLOT_TARGET = Pattern.compile("(?<![a-z])(?:target(?:\\s+(?:is|of))?|chasing)\\s*[:=]?\\s*(" + NUM_EXPR_STR + ")(?![\\d.a-z])");
    private static final Pattern SLOT_REQUIRED_RUNS = Pattern.compile("(?<![a-z])(?:need|needs|needed|requiring|require|requires)\\s+(" + NUM_EXPR_STR + ")\\s+(?:more\\s+)?runs?(?![a-z])");
    private static final Pattern SLOT_RUNS_BEFORE = Pattern.compile("(?<![a-z\\d.])(" + NUM_EXPR_STR + ")\\s+(?:more\\s+)?runs?(?![a-z])");
    private static final Pattern SLOT_FOR_RUNS = Pattern.compile(
            "(?<![a-z])for\\s+(" + NUM_EXPR_STR + ")(?!\\s*(?:wicket|wickets|wkt|ball|balls|over|overs|wide|wides|bye|byes|leg|no[-\\s]+ball|extra|extras|the))(?![\\d.a-z])"
    );
    private static final Pattern SLOT_MADE_OFF = Pattern.compile(
            "(?<![a-z])(?:made|scored)\\s+(" + NUM_EXPR_STR + ")(?!\\s*(?:wicket|wickets|wkt|four|fours|six|sixes|wide|wides|bye|byes|extra|extras))(?![\\d.a-z])"
    );

    private static final Pattern PRECEDED_BY_COUNT_PATTERN = Pattern.compile(
            "(?:\\d+|zero|no|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|twenty|thirty|forty|fifty|sixty|seventy|eighty|ninety)\\s+$"
    );
    private static final Pattern PRECEDED_BY_NON_NUMERIC_ONE = Pattern.compile(
            "(?:no|any|some|every|this|that|another|which|each|good|big|fine|nice|great|tough|quick|short|full|slow|fast|tight|lovely|wild|straight|cracking)\\s+$"
    );
    private static final Pattern ORDINAL_VERIFIED_NOUN_AFTER = Pattern.compile(
            "^\\s+(innings|overs?|balls?|deliver(?:y|ies)|wickets?|wkts?|runs?|fours?|sixes?|six)(?![a-z])"
    );

    private static final Map<String, Integer> CARDINALS = buildCardinals();
    private static final Map<String, Integer> TENS = buildTens();
    private static final Map<String, Integer> ORDINALS = buildOrdinals();
    private static final Set<String> ALL_ROSTER_NAMES = buildRosterSet();

    private record SlotExpectations(
            Map<String, Set<String>> slots,
            Set<String> slashPairs,
            boolean isSingleBall
    ) {
        boolean allows(String slot, String rawValue) {
            Set<String> allowed = slots.get(slot);
            if (allowed == null) {
                return true; // Slot not constrained by provided facts.
            }
            return allowed.contains(normalizeNumber(rawValue));
        }

        boolean hasSlot(String slot) {
            return slots.containsKey(slot);
        }
    }

    private FactVerifier() {
    }

    /**
     * Backward-compatible entry point (checks numbers, word-numbers, ordinals/plurals, and player names).
     */
    public static boolean verify(
            String candidate,
            Set<String> allowedNumbers,
            Set<String> allowedPlayerNames,
            Set<String> requiredPlayerNames
    ) {
        return verify(candidate, Map.of(), allowedNumbers, allowedPlayerNames, requiredPlayerNames);
    }

    /**
     * Full verification against both allowed values and structured stat-slot {@code facts}.
     */
    public static boolean verify(
            String candidate,
            Map<String, Object> facts,
            Set<String> allowedNumbers,
            Set<String> allowedPlayerNames,
            Set<String> requiredPlayerNames
    ) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }

        String lower = candidate.toLowerCase(Locale.ROOT);
        Set<String> normalizedAllowedNums = new HashSet<>();
        for (String num : allowedNumbers) {
            normalizedAllowedNums.add(normalizeNumber(num));
        }
        SlotExpectations expectations = buildExpectations(facts == null ? Map.of() : facts);

        // 1. Check all digit tokens, including ordinals (4th), pluralized forms (100s, 50s, 4s), and attached suffixes.
        Matcher numMatcher = NUMBER_TOKEN_PATTERN.matcher(lower);
        while (numMatcher.find()) {
            String numStr = numMatcher.group(1);
            String suffix = numMatcher.group(2);
            String norm = normalizeNumber(numStr);
            if (!normalizedAllowedNums.contains(norm)) {
                return false;
            }
            if (!suffix.isEmpty()) {
                if (!checkNumericSuffix(lower, numMatcher.end(), numStr, norm, suffix, facts, expectations)) {
                    return false;
                }
            }
        }

        // 2. Check word-numbers (compounds, special cricket terms, cardinals, ordinals).
        if (!checkWordNumbers(lower, normalizedAllowedNums, facts != null && !facts.isEmpty())) {
            return false;
        }

        // 3. Check stat-slot bindings when structured facts are provided (catches correct numbers in the wrong place).
        if (!expectations.slots().isEmpty() && !checkSlotBindings(lower, expectations)) {
            return false;
        }

        // 4. No roster player outside allowedPlayerNames may be mentioned.
        Set<String> allowedLower = new HashSet<>();
        for (String name : allowedPlayerNames) {
            allowedLower.add(name.toLowerCase(Locale.ROOT));
            for (String token : name.toLowerCase(Locale.ROOT).split("\\s+")) {
                if (token.length() >= 3) {
                    allowedLower.add(token);
                }
            }
        }

        for (String rosterName : ALL_ROSTER_NAMES) {
            String rnLower = rosterName.toLowerCase(Locale.ROOT);
            if (!allowedLower.contains(rnLower) && containsWordOrPhrase(lower, rnLower)) {
                return false;
            }
            for (String part : rnLower.split("\\s+")) {
                if (part.length() >= 4 && !allowedLower.contains(part) && containsWordOrPhrase(lower, part)) {
                    return false;
                }
            }
        }

        // 5. Required entity names (e.g., batter or top scorer) must appear when provided.
        for (String req : requiredPlayerNames) {
            String reqLower = req.toLowerCase(Locale.ROOT);
            String lastName = reqLower.contains(" ") ? reqLower.substring(reqLower.lastIndexOf(' ') + 1) : reqLower;
            if (!lower.contains(reqLower) && !containsWordOrPhrase(lower, lastName)) {
                return false;
            }
        }

        return true;
    }

    private static boolean checkNumericSuffix(
            String lower,
            int endIdx,
            String numStr,
            String norm,
            String suffix,
            Map<String, Object> facts,
            SlotExpectations expectations
    ) {
        if (suffix.equals("st") || suffix.equals("nd") || suffix.equals("rd") || suffix.equals("th")) {
            // When structured facts are present, ordinals must modify a verified cricket noun (reject orphan "his 4th!").
            if (facts != null && !facts.isEmpty()) {
                String tail = lower.substring(endIdx);
                if (!ORDINAL_VERIFIED_NOUN_AFTER.matcher(tail).find()) {
                    return false;
                }
            }
            return true;
        }
        if (suffix.equals("s")) {
            // Pluralized decades/milestones (100s, 50s, 30s, 20s, 10s) are never valid single-match claims.
            BigDecimal val;
            try {
                val = new BigDecimal(numStr);
            } catch (NumberFormatException ex) {
                return false;
            }
            if (val.compareTo(BigDecimal.TEN) >= 0) {
                return false;
            }
            // Allow "4s" / "6s" only if the fact map explicitly contains non-zero fours/sixes or that boundary ball.
            if ("4".equals(norm)) {
                return expectations.hasSlot("fours") && !expectations.slots().get("fours").equals(Set.of("0"));
            }
            if ("6".equals(norm)) {
                return expectations.hasSlot("sixes") && !expectations.slots().get("sixes").equals(Set.of("0"));
            }
            return false;
        }
        // Any other attached letter suffix (e.g., 5fer, 4for, 140kph, 100x) is not grounded in computed facts.
        return false;
    }

    private static boolean checkWordNumbers(String lower, Set<String> allowedNums, boolean hasFacts) {
        boolean[] consumed = new boolean[lower.length()];

        // 2a. Compound tens + unit/ordinal (e.g., "twenty-five", "thirty two", "twenty-first").
        Matcher comp = COMPOUND_TENS_PATTERN.matcher(lower);
        while (comp.find()) {
            markConsumed(consumed, comp.start(), comp.end());
            int tensVal = TENS.get(comp.group(1));
            String second = comp.group(2);
            boolean isOrdinal = ORDINALS.containsKey(second);
            int unitVal = isOrdinal ? ORDINALS.get(second) : CARDINALS.get(second);
            String value = String.valueOf(tensVal + unitVal);
            if (!allowedNums.contains(value)) {
                return false;
            }
            if (isOrdinal && hasFacts && !ORDINAL_VERIFIED_NOUN_AFTER.matcher(lower.substring(comp.end())).find()) {
                return false;
            }
        }

        // 2b. "one hundred", "two hundred", "a hundred", etc.
        Matcher hund = HUNDRED_COMPOUND_PATTERN.matcher(lower);
        while (hund.find()) {
            markConsumed(consumed, hund.start(), hund.end());
            String mult = hund.group(1);
            int m = "a".equals(mult) ? 1 : CARDINALS.get(mult);
            if (!allowedNums.contains(String.valueOf(m * 100))) {
                return false;
            }
        }

        // 2c. Special cricket number terms (century=100, half-century=50, hat-trick=3 [always rejected], fifer=5, dozen=12).
        Matcher special = SPECIAL_CRICKET_TERM_PATTERN.matcher(lower);
        while (special.find()) {
            if (isConsumed(consumed, special.start(), special.end())) {
                continue;
            }
            markConsumed(consumed, special.start(), special.end());
            String term = special.group(1).replaceAll("[-\\s]+", " ");
            switch (term) {
                case "hat trick" -> {
                    // Consecutive-ball hat-tricks are never represented in single-ball/summary facts.
                    return false;
                }
                case "century", "ton" -> {
                    if (!allowedNums.contains("100")) return false;
                }
                case "double century" -> {
                    if (!allowedNums.contains("200")) return false;
                }
                case "half century" -> {
                    if (!allowedNums.contains("50")) return false;
                }
                case "half dozen" -> {
                    if (!allowedNums.contains("6")) return false;
                }
                case "dozen" -> {
                    if (!allowedNums.contains("12")) return false;
                }
                case "five for", "five fer", "fifer" -> {
                    if (!allowedNums.contains("5")) return false;
                }
                case "four for", "four fer" -> {
                    if (!allowedNums.contains("4")) return false;
                }
                default -> {
                    return false;
                }
            }
        }

        // 2d. Individual cardinal and ordinal words.
        Matcher word = WORD_TOKEN_PATTERN.matcher(lower);
        while (word.find()) {
            if (isConsumed(consumed, word.start(), word.end())) {
                continue;
            }
            String token = word.group(1);
            if (ORDINALS.containsKey(token)) {
                String value = String.valueOf(ORDINALS.get(token));
                if (!allowedNums.contains(value)) {
                    return false;
                }
                if (hasFacts && !ORDINAL_VERIFIED_NOUN_AFTER.matcher(lower.substring(word.end())).find()) {
                    return false;
                }
                continue;
            }

            // Skip plural boundary stat nouns ("0 fours", "2 sixes", "no fours").
            if ("fours".equals(token) || "sixes".equals(token)) {
                continue;
            }
            // Skip singular boundary stat noun when immediately preceded by a count ("1 four", "1 six", "no four").
            if (("four".equals(token) || "six".equals(token))
                    && PRECEDED_BY_COUNT_PATTERN.matcher(lower.substring(0, word.start())).find()) {
                continue;
            }
            // Skip non-numeric English pronoun/adjective uses of "one" ("this one", "no one", "another one").
            if ("one".equals(token)
                    && PRECEDED_BY_NON_NUMERIC_ONE.matcher(lower.substring(0, word.start())).find()) {
                continue;
            }

            if (CARDINALS.containsKey(token)) {
                String value = String.valueOf(CARDINALS.get(token));
                if (!allowedNums.contains(value)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean checkSlotBindings(String lower, SlotExpectations ex) {
        // 3a. Slash pairs (team score "159/6" or bowling figures "2/29").
        Matcher slash = SLASH_PAIR_PATTERN.matcher(lower);
        while (slash.find()) {
            String pair = normalizeNumber(slash.group(1)) + "/" + normalizeNumber(slash.group(2));
            if (ex.isSingleBall() || (!ex.slashPairs().isEmpty() && !ex.slashPairs().contains(pair))) {
                return false;
            }
        }

        // 3b. Dotted over notation (e.g., 16.3, 2.4).
        if (ex.hasSlot("overBall")) {
            Matcher dotted = DOTTED_OVER_PATTERN.matcher(lower);
            while (dotted.find()) {
                String val = normalizeNumber(dotted.group(1));
                // Allow matching economy or run rate decimals too (e.g. 9.67).
                boolean ok = ex.allows("overBall", val)
                        || (ex.hasSlot("runRate") && ex.allows("runRate", val))
                        || (ex.hasSlot("economy") && ex.allows("economy", val));
                if (!ok) {
                    return false;
                }
            }
        }

        // 3c. Ordinals attached to cricket nouns (e.g., "4th wicket", "2nd innings", "1st over").
        Matcher ord = SLOT_ORDINAL_NOUN.matcher(lower);
        while (ord.find()) {
            String val = parseNumberExpr(ord.group(1));
            String noun = ord.group(2);
            if (val == null) return false;
            String slot = switch (noun) {
                case "innings" -> "innings";
                case "over", "overs" -> "over";
                case "ball", "balls", "delivery", "deliveries" -> "ball";
                case "wicket", "wickets", "wkt", "wkts" -> "wickets";
                case "run", "runs" -> "runs";
                case "four", "fours" -> "fours";
                case "six", "sixes" -> "sixes";
                default -> null; // "times" etc. rejected earlier if facts present
            };
            if (slot != null && !ex.allows(slot, val)) {
                return false;
            }
        }

        // 3d. Labeled numeric slots (prefix and suffix forms).
        if (!checkLabeled(SLOT_INNINGS_AFTER, lower, ex, "innings")) return false;
        if (!checkOverAfter(lower, ex)) return false;
        if (!checkLabeled(SLOT_BALL_AFTER, lower, ex, "ball")) return false;
        if (!checkLabeled(SLOT_OVERS_BEFORE, lower, ex, "overs")) return false;
        if (!checkLabeled(SLOT_OVER_SINGULAR_BEFORE, lower, ex, "overs", "over")) return false;
        if (!checkLabeled(SLOT_BALLS_BEFORE, lower, ex, "balls")) return false;
        if (!checkLabeled(SLOT_WICKETS_BEFORE, lower, ex, "wickets")) return false;
        if (!checkLabeled(SLOT_FOURS_BEFORE, lower, ex, "fours")) return false;
        if (!checkLabeled(SLOT_SIXES_BEFORE, lower, ex, "sixes")) return false;
        if (!checkLabeled(SLOT_WIDES_BEFORE, lower, ex, "wides")) return false;
        if (!checkLabeled(SLOT_WIDES_AFTER, lower, ex, "wides")) return false;
        if (!checkLabeled(SLOT_NO_BALLS_BEFORE, lower, ex, "noBalls")) return false;
        if (!checkLabeled(SLOT_NO_BALLS_AFTER, lower, ex, "noBalls")) return false;
        if (!checkLabeled(SLOT_LEG_BYES_BEFORE, lower, ex, "legByes")) return false;
        if (!checkLabeled(SLOT_LEG_BYES_AFTER, lower, ex, "legByes")) return false;
        if (!checkLabeled(SLOT_BYES_BEFORE, lower, ex, "byes")) return false;
        if (!checkLabeled(SLOT_BYES_AFTER, lower, ex, "byes")) return false;
        if (!checkLabeled(SLOT_EXTRAS_BEFORE, lower, ex, "extras")) return false;
        if (!checkLabeled(SLOT_EXTRAS_AFTER, lower, ex, "extras")) return false;
        if (!checkLabeled(SLOT_RUN_RATE, lower, ex, "runRate")) return false;
        if (!checkLabeled(SLOT_ECONOMY, lower, ex, "economy")) return false;
        if (!checkLabeled(SLOT_TARGET, lower, ex, "target")) return false;
        if (!checkLabeled(SLOT_REQUIRED_RUNS, lower, ex, "requiredRuns", "runs")) return false;
        if (!checkLabeled(SLOT_RUNS_BEFORE, lower, ex, "runs", "requiredRuns")) return false;
        if (!checkLabeled(SLOT_FOR_RUNS, lower, ex, "runs")) return false;
        if (!checkLabeled(SLOT_MADE_OFF, lower, ex, "runs")) return false;

        return true;
    }

    private static boolean checkOverAfter(String lower, SlotExpectations ex) {
        Matcher m = SLOT_OVER_AFTER.matcher(lower);
        while (m.find()) {
            String rawExpr = m.group(1);
            String val = parseNumberExpr(rawExpr);
            if (val == null) continue;
            if (rawExpr.contains(".")) {
                if (ex.hasSlot("overBall") && !ex.allows("overBall", val)) {
                    return false;
                }
            } else if (ex.hasSlot("over") && !ex.allows("over", val)) {
                return false;
            }
        }
        return true;
    }

    private static boolean checkLabeled(Pattern pattern, String lower, SlotExpectations ex, String primarySlot) {
        return checkLabeled(pattern, lower, ex, primarySlot, null);
    }

    private static boolean checkLabeled(
            Pattern pattern,
            String lower,
            SlotExpectations ex,
            String primarySlot,
            String fallbackSlot
    ) {
        Matcher m = pattern.matcher(lower);
        while (m.find()) {
            String rawExpr = m.group(1);
            // Skip "no four" / "no six" boundary noun checks if any, and parse numeric value.
            String val = parseNumberExpr(rawExpr);
            if (val == null) continue;
            if (ex.hasSlot(primarySlot)) {
                if (!ex.allows(primarySlot, val)) {
                    // For "need 12 more runs" vs "12 runs", allow requiredRuns when primarySlot is runs.
                    if (fallbackSlot != null && ex.hasSlot(fallbackSlot) && ex.allows(fallbackSlot, val)) {
                        continue;
                    }
                    return false;
                }
            } else if (fallbackSlot != null && ex.hasSlot(fallbackSlot)) {
                if (!ex.allows(fallbackSlot, val)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static SlotExpectations buildExpectations(Map<String, Object> facts) {
        Map<String, Set<String>> slots = new HashMap<>();
        Set<String> slashPairs = new HashSet<>();
        if (facts.isEmpty()) {
            return new SlotExpectations(slots, slashPairs, false);
        }

        boolean isSingleBall = facts.containsKey("runsBat") && facts.containsKey("ballInOver");
        if (isSingleBall) {
            addSlot(slots, "innings", facts.get("innings"));
            addSlot(slots, "over", facts.get("over"));
            addSlot(slots, "ball", facts.get("ballInOver"));
            addSlot(slots, "overBall", facts.get("overBall"));
            addSlot(slots, "runs", facts.get("runsBat"));
            addSlot(slots, "runs", facts.get("total"));
            addSlot(slots, "extras", facts.get("extras"));
            boolean wicket = Boolean.TRUE.equals(facts.get("wicket"));
            addSlot(slots, "wickets", wicket ? 1 : 0);
            int runsBat = toInt(facts.get("runsBat"), 0);
            int extras = toInt(facts.get("extras"), 0);
            String extraType = String.valueOf(facts.getOrDefault("extraType", "NONE"));
            boolean batCounts = "NONE".equals(extraType) || "NO_BALL".equals(extraType);
            addSlot(slots, "fours", (batCounts && runsBat == 4) ? 1 : 0);
            addSlot(slots, "sixes", (batCounts && runsBat == 6) ? 1 : 0);
            addSlot(slots, "wides", "WIDE".equals(extraType) ? extras : 0);
            addSlot(slots, "noBalls", "NO_BALL".equals(extraType) ? extras : 0);
            addSlot(slots, "byes", "BYE".equals(extraType) ? extras : 0);
            addSlot(slots, "legByes", "LEG_BYE".equals(extraType) ? extras : 0);
            return new SlotExpectations(slots, slashPairs, true);
        }

        // Aggregate / Ask / Innings Summary facts
        addSlot(slots, "innings", facts.get("innings"));
        addSlot(slots, "over", facts.get("over"));
        addSlot(slots, "overs", facts.get("overs"));
        addSlot(slots, "overBall", facts.get("overs"));
        addSlot(slots, "runs", facts.get("runs"));
        addSlot(slots, "runs", facts.get("runsConceded"));
        addSlot(slots, "runs", facts.get("topBatterRuns"));
        addSlot(slots, "requiredRuns", facts.get("requiredRuns"));
        addSlot(slots, "target", facts.get("target"));
        addSlot(slots, "balls", facts.get("ballsFaced"));
        addSlot(slots, "balls", facts.get("topBatterBalls"));
        addSlot(slots, "wickets", facts.get("wickets"));
        addSlot(slots, "wickets", facts.get("topBowlerWickets"));
        addSlot(slots, "fours", facts.get("fours"));
        addSlot(slots, "fours", facts.get("topBatterFours"));
        addSlot(slots, "sixes", facts.get("sixes"));
        addSlot(slots, "sixes", facts.get("topBatterSixes"));
        addSlot(slots, "extras", facts.get("total"));
        addSlot(slots, "extras", facts.get("extras"));
        addSlot(slots, "wides", facts.get("wides"));
        addSlot(slots, "noBalls", facts.get("noBalls"));
        addSlot(slots, "byes", facts.get("byes"));
        addSlot(slots, "legByes", facts.get("legByes"));
        addSlot(slots, "runRate", facts.get("runRate"));
        addSlot(slots, "economy", facts.get("economy"));
        addSlot(slots, "overs", facts.get("topBowlerOvers"));
        addSlot(slots, "overBall", facts.get("topBowlerOvers"));

        // Slash pairs: team score runs/wickets, bowler wickets/runsConceded.
        if (facts.containsKey("runs") && facts.containsKey("wickets")) {
            slashPairs.add(normalizeNumber(String.valueOf(facts.get("runs")))
                    + "/" + normalizeNumber(String.valueOf(facts.get("wickets"))));
        }
        if (facts.containsKey("wickets") && facts.containsKey("runsConceded")) {
            slashPairs.add(normalizeNumber(String.valueOf(facts.get("wickets")))
                    + "/" + normalizeNumber(String.valueOf(facts.get("runsConceded"))));
        }
        if (facts.containsKey("topBowlerWickets") && facts.containsKey("topBowlerRunsConceded")) {
            slashPairs.add(normalizeNumber(String.valueOf(facts.get("topBowlerWickets")))
                    + "/" + normalizeNumber(String.valueOf(facts.get("topBowlerRunsConceded"))));
        }

        // For SCORE/RUN_RATE/summary where overs is e.g. "16.3", allow singular "over" only to match exact integer/overs.
        if (facts.containsKey("overs") && !facts.containsKey("over")) {
            String ov = String.valueOf(facts.get("overs"));
            if (ov.contains(".")) {
                addSlot(slots, "over", ov.substring(0, ov.indexOf('.')));
            }
        }

        return new SlotExpectations(slots, slashPairs, false);
    }

    private static void addSlot(Map<String, Set<String>> slots, String key, Object val) {
        if (val == null) return;
        slots.computeIfAbsent(key, k -> new HashSet<>()).add(normalizeNumber(String.valueOf(val)));
    }

    private static int toInt(Object val, int fallback) {
        if (val instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(val));
        } catch (Exception ex) {
            return fallback;
        }
    }

    private static String parseNumberExpr(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        // Strip digit ordinal suffix
        if (s.matches("\\d+(?:st|nd|rd|th)")) {
            return normalizeNumber(s.substring(0, s.length() - 2));
        }
        if (s.matches("\\d+(?:\\.\\d+)?")) {
            return normalizeNumber(s);
        }
        if (ORDINALS.containsKey(s)) {
            return String.valueOf(ORDINALS.get(s));
        }
        if (CARDINALS.containsKey(s)) {
            return String.valueOf(CARDINALS.get(s));
        }
        String[] parts = s.split("[-\\s]+");
        if (parts.length == 2 && TENS.containsKey(parts[0])) {
            int t = TENS.get(parts[0]);
            if (ORDINALS.containsKey(parts[1])) {
                return String.valueOf(t + ORDINALS.get(parts[1]));
            }
            if (CARDINALS.containsKey(parts[1])) {
                return String.valueOf(t + CARDINALS.get(parts[1]));
            }
        }
        return null;
    }

    public static String normalizeNumber(String raw) {
        try {
            return new BigDecimal(raw.trim()).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return raw.trim();
        }
    }

    private static void markConsumed(boolean[] consumed, int start, int end) {
        for (int i = start; i < end && i < consumed.length; i++) {
            consumed[i] = true;
        }
    }

    private static boolean isConsumed(boolean[] consumed, int start, int end) {
        for (int i = start; i < end && i < consumed.length; i++) {
            if (consumed[i]) return true;
        }
        return false;
    }

    private static boolean containsWordOrPhrase(String text, String phrase) {
        Pattern p = Pattern.compile("(?<![a-z])" + Pattern.quote(phrase) + "(?![a-z])");
        return p.matcher(text).find();
    }

    private static Map<String, Integer> buildCardinals() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("zero", 0); m.put("nil", 0);
        m.put("one", 1); m.put("two", 2); m.put("three", 3); m.put("four", 4);
        m.put("five", 5); m.put("six", 6); m.put("seven", 7); m.put("eight", 8);
        m.put("nine", 9); m.put("ten", 10); m.put("eleven", 11); m.put("twelve", 12);
        m.put("thirteen", 13); m.put("fourteen", 14); m.put("fifteen", 15);
        m.put("sixteen", 16); m.put("seventeen", 17); m.put("eighteen", 18); m.put("nineteen", 19);
        m.put("twenty", 20); m.put("thirty", 30); m.put("forty", 40); m.put("fifty", 50);
        m.put("sixty", 60); m.put("seventy", 70); m.put("eighty", 80); m.put("ninety", 90);
        m.put("hundred", 100); m.put("thousand", 1000); m.put("million", 1_000_000);
        m.put("dozen", 12);
        return Map.copyOf(m);
    }

    private static Map<String, Integer> buildTens() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("twenty", 20); m.put("thirty", 30); m.put("forty", 40); m.put("fifty", 50);
        m.put("sixty", 60); m.put("seventy", 70); m.put("eighty", 80); m.put("ninety", 90);
        return Map.copyOf(m);
    }

    private static Map<String, Integer> buildOrdinals() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("first", 1); m.put("second", 2); m.put("third", 3); m.put("fourth", 4);
        m.put("fifth", 5); m.put("sixth", 6); m.put("seventh", 7); m.put("eighth", 8);
        m.put("ninth", 9); m.put("tenth", 10); m.put("eleventh", 11); m.put("twelfth", 12);
        m.put("thirteenth", 13); m.put("fourteenth", 14); m.put("fifteenth", 15);
        m.put("sixteenth", 16); m.put("seventeenth", 17); m.put("eighteenth", 18);
        m.put("nineteenth", 19); m.put("twentieth", 20);
        return Map.copyOf(m);
    }

    private static Set<String> buildRosterSet() {
        Set<String> all = new HashSet<>();
        all.addAll(CricketEngine.TEAM_A_BATTERS);
        all.addAll(CricketEngine.TEAM_A_BOWLERS);
        all.addAll(CricketEngine.TEAM_B_BATTERS);
        all.addAll(CricketEngine.TEAM_B_BOWLERS);
        return Set.copyOf(all);
    }
}
