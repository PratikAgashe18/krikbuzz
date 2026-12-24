package com.krikbuzz.live.chat;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Local moderation fallback covering English, Hindi (Devanagari), and Hinglish profanity/abuse.
 * Uses normalization (lowercase, leetspeak, repeated-character collapsing) and word boundaries
 * to minimize false positives on normal cricket chat.
 */
public final class BlocklistModeration {

    private static final List<String> LATIN_TERMS = List.of(
            // English
            "fuck", "fucking", "fucker", "motherfucker", "fck", "fuk", "fking",
            "shit", "bullshit", "bitch",
            "asshole", "bastard", "idiot", "moron", "retard", "cunt", "dick", "slut",
            "whore", "kys", "kill yourself", "end your life",
            "go jump off a cliff", "jump off a cliff", "go die",
            "everyone hates you", "nobody wants you here", "disappear forever",
            // Hinglish (romanized Hindi abuse & harassment phrases)
            "madarchod", "mc", "bhenchod", "behenchod", "bc", "chutiya", "chutiye",
            "harami", "kamina", "kamine", "gandu", "bhosdike", "bsdk", "lodu",
            "randi", "kutte", "kutta", "sala", "suar", "ullu ka pattha", "bakwas mat kar",
            "dafa ho ja", "ghatiya aadmi", "mar jao", "mar ja", "nikal yahan se"
    );

    private static final List<String> DEVANAGARI_TERMS = List.of(
            "मादरचोद", "बहनचोद", "चूतिया", "हरामी", "कमीना", "गांडू", "भोसड़ीके",
            "रंडी", "कुत्ते", "कुत्ता", "लौडू", "सुअर",
            "मर जाओ", "मर जा", "दफा हो जा", "घटिया आदमी", "घटिया इंसान", "किसी काम के नहीं"
    );

    private static final List<Pattern> LATIN_PATTERNS = LATIN_TERMS.stream()
            .map(term -> Pattern.compile("(?<![a-z0-9])" + Pattern.quote(term) + "(?![a-z0-9])"))
            .toList();

    private BlocklistModeration() {
    }

    public static boolean isAbusive(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return false;
        }
        for (String term : DEVANAGARI_TERMS) {
            if (rawText.contains(term)) {
                return true;
            }
        }

        String normalized = normalizeLatin(rawText, true);
        String deobfuscated = normalizeLatin(rawText, false);
        String collapsed = collapseRepeats(normalized);
        String deobfuscatedCollapsed = collapseRepeats(deobfuscated);
        for (Pattern pattern : LATIN_PATTERNS) {
            if (pattern.matcher(normalized).find()
                    || pattern.matcher(deobfuscated).find()
                    || pattern.matcher(collapsed).find()
                    || pattern.matcher(deobfuscatedCollapsed).find()) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeLatin(String input, boolean punctuationToSpace) {
        String lower = input.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            switch (c) {
                case '0' -> sb.append('o');
                case '1', '!' -> sb.append('i');
                case '3' -> sb.append('e');
                case '4', '@' -> sb.append('a');
                case '5', '$' -> sb.append('s');
                case '*', '_', '-', '.' -> {
                    if (punctuationToSpace) {
                        sb.append(' ');
                    }
                }
                default -> sb.append(c);
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static String collapseRepeats(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        char prev = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c != prev) {
                sb.append(c);
                prev = c;
            }
        }
        return sb.toString();
    }
}
