package com.kotobacraft.core.challenge;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * Anti-spam challenge queue: exactly one active challenge, plus a de-duplicated waiting queue (max 3 by default).
 * Duplicate offers (same target) merge their item counts into the existing challenge instead of queueing again.
 */
public final class ChallengeQueue {
    public static final int DEFAULT_MAX_QUEUED = 3;

    public enum OfferResult { STARTED_SLOT_FREE, QUEUED, MERGED, DROPPED_FULL }

    private final int maxQueued;
    private final Deque<Challenge> waiting = new ArrayDeque<>();
    private Challenge active;

    public ChallengeQueue() {
        this(DEFAULT_MAX_QUEUED);
    }

    public ChallengeQueue(int maxQueued) {
        this.maxQueued = Math.max(0, maxQueued);
    }

    public OfferResult offer(Challenge c) {
        return offer(c, false);
    }

    /** @param urgent put at the head of the queue (e.g. a mob shout) */
    public OfferResult offer(Challenge c, boolean urgent) {
        String key = c.dedupKey();
        if (active != null && active.dedupKey().equals(key)) {
            active.count += c.count;
            return OfferResult.MERGED;
        }
        for (Challenge w : waiting) {
            if (w.dedupKey().equals(key)) {
                w.count += c.count;
                return OfferResult.MERGED;
            }
        }
        if (waiting.size() >= maxQueued) {
            if (!urgent) return OfferResult.DROPPED_FULL;
            waiting.pollLast();
        }
        if (urgent) waiting.addFirst(c);
        else waiting.addLast(c);
        return active == null ? OfferResult.STARTED_SLOT_FREE : OfferResult.QUEUED;
    }

    /** Promotes the next waiting challenge if none is active; returns the newly active one or null. */
    public Challenge startNext(long nowMs, long timeLimitMs) {
        if (active != null || waiting.isEmpty()) return null;
        active = waiting.pollFirst();
        active.startedMs = nowMs;
        active.deadlineMs = nowMs + timeLimitMs;
        return active;
    }

    public Challenge active() {
        return active;
    }

    /** Clears the active challenge if it has this id; returns it (or null if the id is stale). */
    public Challenge complete(long id) {
        if (active == null || active.id != id) return null;
        Challenge done = active;
        active = null;
        return done;
    }

    public boolean contains(String dedupKey) {
        if (active != null && active.dedupKey().equals(dedupKey)) return true;
        for (Challenge w : waiting) if (w.dedupKey().equals(dedupKey)) return true;
        return false;
    }

    public void removeWaiting(String dedupKey) {
        for (Iterator<Challenge> it = waiting.iterator(); it.hasNext(); ) {
            if (it.next().dedupKey().equals(dedupKey)) it.remove();
        }
    }

    public int waitingCount() {
        return waiting.size();
    }

    public void clear() {
        waiting.clear();
        active = null;
    }
}
