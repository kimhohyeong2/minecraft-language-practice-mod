package com.kotobacraft.core.srs;

/**
 * Spaced-repetition math. Protection cooldown after passing, per mastery level:
 * Lv.1 = 3m, Lv.2 = 7m, Lv.3 = 15m, Lv.4 = 30m, Lv.5 = 60m (multiplied by {@code cooldownScale}).
 */
public final class SrsMath {
    public static final int MAX_LEVEL = 5;
    /** Index = level. Lv.0 has no protection. */
    private static final int[] INTERVAL_MINUTES = {0, 3, 7, 15, 30, 60};
    /** Short anti-spam delay after a failed challenge before the same word can re-trigger. */
    public static final long FAIL_RETRY_DELAY_MS = 10_000L;
    /** Delay after a skipped challenge (sidecar offline) so pickups don't spam. */
    public static final long SKIP_RETRY_DELAY_MS = 60_000L;

    private SrsMath() {}

    public static int clampLevel(int level) {
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    public static int intervalMinutes(int level) {
        return INTERVAL_MINUTES[clampLevel(level)];
    }

    public static long cooldownMs(int level, double cooldownScale) {
        double scale = Double.isNaN(cooldownScale) || cooldownScale <= 0 ? 1.0 : cooldownScale;
        return Math.round(intervalMinutes(level) * 60_000L * scale);
    }

    /** New mastery level after a graded attempt. Good/Perfect +1 (cap 5); fail/timeout -1 (floor 0); skip unchanged. */
    public static int nextLevel(int level, Tier tier) {
        return switch (tier) {
            case PERFECT, GOOD -> clampLevel(level + 1);
            case FAIL, TIMEOUT -> clampLevel(level - 1);
            case SKIPPED -> clampLevel(level);
        };
    }

    /** Absolute due time after the attempt resolved at {@code nowMs}. */
    public static long nextDueAt(int newLevel, Tier tier, long nowMs, double cooldownScale) {
        return switch (tier) {
            case PERFECT, GOOD -> nowMs + cooldownMs(newLevel, cooldownScale);
            case FAIL, TIMEOUT -> nowMs + FAIL_RETRY_DELAY_MS;
            case SKIPPED -> nowMs + SKIP_RETRY_DELAY_MS;
        };
    }

    /** Remaining protection in ms (0 when due). */
    public static long remainingMs(MasteryRecord r, long nowMs) {
        return r == null ? 0 : Math.max(0, r.dueAtMs - nowMs);
    }
}
