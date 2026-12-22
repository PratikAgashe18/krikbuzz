package com.krikbuzz.live.prediction;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum PredictionBucket {
    LOW("0-5", 0),
    MEDIUM("6-10", 1),
    HIGH("11+", 2);

    private final String label;
    private final int order;

    PredictionBucket(String label, int order) {
        this.label = label;
        this.order = order;
    }

    @JsonValue
    public String label() {
        return label;
    }

    public int order() {
        return order;
    }

    @JsonCreator
    public static PredictionBucket fromLabel(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Bucket must be one of: 0-5, 6-10, 11+");
        }
        String trimmed = value.trim();
        for (PredictionBucket b : values()) {
            if (b.label.equals(trimmed)) {
                return b;
            }
        }
        throw new IllegalArgumentException("Invalid bucket '" + value + "'. Must be one of: 0-5, 6-10, 11+");
    }

    public static PredictionBucket forRuns(int totalRuns) {
        if (totalRuns < 0) {
            throw new IllegalArgumentException("Total runs cannot be negative: " + totalRuns);
        }
        if (totalRuns <= 5) {
            return LOW;
        }
        if (totalRuns <= 10) {
            return MEDIUM;
        }
        return HIGH;
    }

    public int scoreAgainst(PredictionBucket actual) {
        int diff = Math.abs(this.order - actual.order);
        return switch (diff) {
            case 0 -> 10;
            case 1 -> 3;
            default -> 0;
        };
    }
}
