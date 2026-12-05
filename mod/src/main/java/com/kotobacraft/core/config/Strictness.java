package com.kotobacraft.core.config;

import com.google.gson.annotations.SerializedName;

/** Strictness presets from CONTRACTS.md §3. */
public enum Strictness {
    @SerializedName("lenient") LENIENT("lenient", 0.65, 0.00, 0.00, 15),
    @SerializedName("balanced") BALANCED("balanced", 0.78, 0.35, 0.55, 12),
    @SerializedName("strict") STRICT("strict", 0.88, 0.45, 0.75, 10),
    @SerializedName("master") MASTER("master", 0.90, 0.50, 0.80, 8);

    public final String wire;
    public final double phonemeThreshold;
    public final double pitchWeight;
    public final double pitchPassMin;
    public final int defaultTimeLimitSec;

    Strictness(String wire, double phonemeThreshold, double pitchWeight, double pitchPassMin, int defaultTimeLimitSec) {
        this.wire = wire;
        this.phonemeThreshold = phonemeThreshold;
        this.pitchWeight = pitchWeight;
        this.pitchPassMin = pitchPassMin;
        this.defaultTimeLimitSec = defaultTimeLimitSec;
    }

    public static Strictness fromWire(String s) {
        for (Strictness v : values()) if (v.wire.equalsIgnoreCase(s) || v.name().equalsIgnoreCase(s)) return v;
        return BALANCED;
    }
}
