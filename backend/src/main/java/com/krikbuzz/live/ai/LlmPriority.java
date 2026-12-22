package com.krikbuzz.live.ai;

public enum LlmPriority {
    /** Moderation and Ask the Match: may use the full RPM budget including reserved capacity. */
    INTERACTIVE,
    /** Ball commentary and background tasks: capped at (rpmLimit - reservedInteractive). */
    BACKGROUND
}
