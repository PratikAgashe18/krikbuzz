package com.krikbuzz.live.ai;

import com.krikbuzz.live.simulator.CricketEngine;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verifies LLM-generated cricket text strictly against computed facts so invented
 * numbers or wrong/hallucinated player names are caught and replaced by templates.
 */
public final class FactVerifier {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("(?<!\\w)\\d+(?:\\.\\d+)?(?!\\w)");
    private static final Set<String> ALL_ROSTER_NAMES = buildRosterSet();

    private FactVerifier() {
    }

    public static boolean verify(
            String candidate,
            Set<String> allowedNumbers,
            Set<String> allowedPlayerNames,
            Set<String> requiredPlayerNames
    ) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }

        // 1. Every numeric token in the reply must match an allowed computed number.
        Set<String> normalizedAllowedNums = new HashSet<>();
        for (String num : allowedNumbers) {
            normalizedAllowedNums.add(normalizeNumber(num));
        }

        Matcher m = NUMBER_PATTERN.matcher(candidate);
        while (m.find()) {
            String found = normalizeNumber(m.group());
            if (!normalizedAllowedNums.contains(found)) {
                return false;
            }
        }

        // 2. No roster player outside allowedPlayerNames may be mentioned.
        String lower = candidate.toLowerCase(Locale.ROOT);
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
            // Check surnames/first names of disallowed players if not shared by an allowed player.
            for (String part : rnLower.split("\\s+")) {
                if (part.length() >= 4 && !allowedLower.contains(part) && containsWordOrPhrase(lower, part)) {
                    return false;
                }
            }
        }

        // 3. Required entity names (e.g., batter or top scorer) must appear when provided.
        for (String req : requiredPlayerNames) {
            String reqLower = req.toLowerCase(Locale.ROOT);
            String lastName = reqLower.contains(" ") ? reqLower.substring(reqLower.lastIndexOf(' ') + 1) : reqLower;
            if (!lower.contains(reqLower) && !containsWordOrPhrase(lower, lastName)) {
                return false;
            }
        }

        return true;
    }

    public static String normalizeNumber(String raw) {
        try {
            return new BigDecimal(raw.trim()).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException ex) {
            return raw.trim();
        }
    }

    private static boolean containsWordOrPhrase(String text, String phrase) {
        Pattern p = Pattern.compile("(?<![a-z])" + Pattern.quote(phrase) + "(?![a-z])");
        return p.matcher(text).find();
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
