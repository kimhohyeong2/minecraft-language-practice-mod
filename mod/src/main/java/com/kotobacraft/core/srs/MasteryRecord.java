package com.kotobacraft.core.srs;

/** Per-word SRS state. Serialized as JSON in the player state file. */
public final class MasteryRecord {
    /** 0 = unlearned ... 5 = mastered. */
    public int level;
    /** Epoch millis at which the protection cooldown expires (the word becomes "due"). 0 = due immediately. */
    public long dueAtMs;
    public long lastSeenMs;
    public int passes;
    public int perfects;
    public int fails;

    public MasteryRecord() {}

    public MasteryRecord(int level, long dueAtMs) {
        this.level = level;
        this.dueAtMs = dueAtMs;
    }

    public boolean isDue(long nowMs) {
        return nowMs >= dueAtMs;
    }

    public MasteryRecord copy() {
        MasteryRecord r = new MasteryRecord(level, dueAtMs);
        r.lastSeenMs = lastSeenMs;
        r.passes = passes;
        r.perfects = perfects;
        r.fails = fails;
        return r;
    }
}
