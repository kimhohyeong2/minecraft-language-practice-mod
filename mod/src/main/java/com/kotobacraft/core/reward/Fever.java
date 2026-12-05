package com.kotobacraft.core.reward;

/** 言霊フィーバー (combo fever) thresholds: 3 / 5 / 10 perfect combo. */
public final class Fever {
    public static final int MAX_SHIELDS = 1;

    private Fever() {}

    /** Fever level newly reached exactly at this combo count, else 0. */
    public static int levelForCombo(int combo) {
        return switch (combo) {
            case 3 -> 1;
            case 5 -> 2;
            case 10 -> 3;
            default -> combo > 10 && combo % 5 == 0 ? 3 : 0;
        };
    }

    public static long durationMs(int level) {
        return switch (level) {
            case 1 -> 30_000L;
            case 2 -> 60_000L;
            case 3 -> 90_000L;
            default -> 0L;
        };
    }

    public static double xpMultiplier(int level) {
        return switch (level) {
            case 1 -> 1.5;
            case 2 -> 2.0;
            case 3 -> 3.0;
            default -> 1.0;
        };
    }
}
