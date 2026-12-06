package com.kotobacraft.server.companion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BuildTrackerTest {
    @Test
    void placeBlockIsRateLimited() {
        BuildTracker t = new BuildTracker();
        assertEquals("place_block", t.onPlace(0, 64, 0, 1_000));
        assertNull(t.onPlace(1, 64, 0, 5_000));
        assertEquals("place_block", t.onPlace(2, 64, 0, 11_000));
    }

    @Test
    void buildTallFiresOncePerSession() {
        BuildTracker t = new BuildTracker();
        long now = 0;
        for (int y = 64; y < 74; y++) assertNotEquals("build_tall", t.onPlace(0, y, 0, now += 500));
        assertEquals("build_tall", t.onPlace(0, 74, 0, now += 500));
        assertNotEquals("build_tall", t.onPlace(0, 80, 0, now += 500));
        // A new session after a long pause starts from the new base.
        assertNotEquals("build_tall", t.onPlace(0, 80, 0, now += BuildTracker.SESSION_GAP_MS + 1));
        assertEquals("build_tall", t.onPlace(0, 90, 0, now += 500));
    }

    @Test
    void farAwayStartsNewSession() {
        BuildTracker t = new BuildTracker();
        t.onPlace(0, 60, 0, 0);
        assertNotEquals("build_tall", t.onPlace(500, 75, 0, 1_000));
    }
}
