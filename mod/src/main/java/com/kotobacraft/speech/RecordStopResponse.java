package com.kotobacraft.speech;

/** POST /record/stop response (CONTRACTS.md §2.4). */
public final class RecordStopResponse {
    public String audioWavB64 = "";
    public long durationMs;
}
