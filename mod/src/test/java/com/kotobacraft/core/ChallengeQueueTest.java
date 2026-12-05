package com.kotobacraft.core;

import com.kotobacraft.core.challenge.Challenge;
import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.challenge.ChallengeQueue;
import com.kotobacraft.core.challenge.ChallengeQueue.OfferResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChallengeQueueTest {
    private long ids;

    private Challenge c(ChallengeKind k, String id, int count) {
        return new Challenge(++ids, k, id, id, count, -1, 0);
    }

    @Test
    void oneActiveDedupedQueueMaxThree() {
        ChallengeQueue q = new ChallengeQueue();
        assertEquals(OfferResult.STARTED_SLOT_FREE, q.offer(c(ChallengeKind.PICKUP, "cobble", 1)));
        Challenge a = q.startNext(1000, 12_000);
        assertNotNull(a);
        assertEquals(13_000, a.deadlineMs);
        assertNull(q.startNext(1000, 12_000), "only one active");

        // 63 more cobblestone mined while active -> merged, not queued
        for (int i = 0; i < 63; i++) assertEquals(OfferResult.MERGED, q.offer(c(ChallengeKind.PICKUP, "cobble", 1)));
        assertEquals(64, a.count);
        assertEquals(0, q.waitingCount());

        // REFRESHER for the same item is the same item-group -> merged
        assertEquals(OfferResult.MERGED, q.offer(c(ChallengeKind.REFRESHER, "cobble", 1)));

        assertEquals(OfferResult.QUEUED, q.offer(c(ChallengeKind.PICKUP, "apple", 1)));
        assertEquals(OfferResult.QUEUED, q.offer(c(ChallengeKind.PICKUP, "bread", 1)));
        assertEquals(OfferResult.MERGED, q.offer(c(ChallengeKind.PICKUP, "apple", 2)));
        assertEquals(OfferResult.QUEUED, q.offer(c(ChallengeKind.PICKUP, "coal", 1)));
        assertEquals(OfferResult.DROPPED_FULL, q.offer(c(ChallengeKind.PICKUP, "iron", 1)), "max 3 waiting");
        assertEquals(3, q.waitingCount());

        assertNull(q.complete(a.id + 999), "stale id ignored");
        assertSame(a, q.complete(a.id));
        Challenge next = q.startNext(2000, 12_000);
        assertEquals("apple", next.targetId);
        assertEquals(3, next.count);
    }

    @Test
    void urgentShoutJumpsTheQueueAndEvictsTail() {
        ChallengeQueue q = new ChallengeQueue();
        q.offer(c(ChallengeKind.PICKUP, "a", 1));
        q.startNext(0, 1000);
        q.offer(c(ChallengeKind.PICKUP, "b", 1));
        q.offer(c(ChallengeKind.PICKUP, "c", 1));
        q.offer(c(ChallengeKind.PICKUP, "d", 1));
        assertEquals(OfferResult.QUEUED, q.offer(c(ChallengeKind.SHOUT, "minecraft:creeper", 0), true));
        assertTrue(q.contains("SHOUT|minecraft:creeper"));
        assertFalse(q.contains("item|d"), "tail evicted");
        q.complete(q.active().id);
        assertEquals(ChallengeKind.SHOUT, q.startNext(0, 1000).kind);
    }
}
