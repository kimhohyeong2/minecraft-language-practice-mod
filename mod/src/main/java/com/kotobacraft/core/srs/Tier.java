package com.kotobacraft.core.srs;

/** Final grade of a challenge. */
public enum Tier {
    PERFECT, GOOD, FAIL, TIMEOUT,
    /** Challenge skipped (sidecar offline + offlineBehavior=skip, or unknown entry): no reward, no penalty. */
    SKIPPED;

    public boolean passed() { return this == PERFECT || this == GOOD; }
    public boolean failed() { return this == FAIL || this == TIMEOUT; }

    /** Maps the speech-engine response {@code tier} string. */
    public static Tier fromWire(String s, boolean passed) {
        if (s != null) {
            switch (s.toLowerCase(java.util.Locale.ROOT)) {
                case "perfect": return passed ? PERFECT : FAIL;
                case "good": case "pass": case "passed": return passed ? GOOD : FAIL;
                case "timeout": return TIMEOUT;
                case "skipped": case "skip": return SKIPPED;
                default: break;
            }
        }
        return passed ? GOOD : FAIL;
    }
}
