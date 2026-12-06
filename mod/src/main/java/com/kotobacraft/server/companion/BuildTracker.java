package com.kotobacraft.server.companion;

/**
 * Pure logic for the building moments (unit-testable, no Minecraft classes).
 * <ul>
 *   <li>{@code place_block}: at most once per {@link #PLACE_COOLDOWN_MS}</li>
 *   <li>{@code build_tall}: once per building session, when a block is placed ≥ {@link #TALL} above the session's lowest block.
 *   A session ends after {@link #SESSION_GAP_MS} without placing, or when the player builds somewhere far away.</li>
 * </ul>
 */
public final class BuildTracker {
    public static final long PLACE_COOLDOWN_MS = 10_000L;
    public static final long SESSION_GAP_MS = 120_000L;
    public static final int TALL = 10;
    public static final int FAR = 48;

    private long lastPlaceMs = Long.MIN_VALUE / 2;
    private long lastPlaceMomentMs = Long.MIN_VALUE / 2;
    private int baseY;
    private int startX, startZ;
    private boolean session;
    private boolean tallFired;

    /** Records a placed block; returns the moment key to fire ("build_tall", "place_block") or null. */
    public String onPlace(int x, int y, int z, long now) {
        boolean newSession = !session || now - lastPlaceMs > SESSION_GAP_MS
                || Math.abs(x - startX) > FAR || Math.abs(z - startZ) > FAR;
        lastPlaceMs = now;
        if (newSession) {
            session = true;
            tallFired = false;
            baseY = y;
            startX = x;
            startZ = z;
        } else if (y < baseY) {
            baseY = y;
        }
        if (!tallFired && y - baseY >= TALL) {
            tallFired = true;
            lastPlaceMomentMs = now;
            return "build_tall";
        }
        if (now - lastPlaceMomentMs >= PLACE_COOLDOWN_MS) {
            lastPlaceMomentMs = now;
            return "place_block";
        }
        return null;
    }
}
