package com.kotobacraft.core.challenge;

/** A queued or active challenge (server side). Mutable count so duplicate pickups merge into one challenge. */
public final class Challenge {
    public final long id;
    public final ChallengeKind kind;
    /** Lexicon id (usually the item registry id, e.g. "minecraft:apple"). */
    public final String targetId;
    /** Item id whose stack is at stake (may differ from targetId for event challenges; null = none). */
    public final String itemId;
    public int count;
    /** Preferred inventory slot for refreshers (-1 = any). */
    public int slot;
    public final long createdMs;
    public long startedMs;
    public long deadlineMs;

    public Challenge(long id, ChallengeKind kind, String targetId, String itemId, int count, int slot, long createdMs) {
        this.id = id;
        this.kind = kind;
        this.targetId = targetId;
        this.itemId = itemId;
        this.count = count;
        this.slot = slot;
        this.createdMs = createdMs;
    }

    /** Dedup key: one pending challenge per kind-group + target. */
    public String dedupKey() {
        String group = kind.itemBound ? "item" : kind.name();
        return group + "|" + targetId;
    }

    public boolean isActive() {
        return startedMs > 0;
    }
}
