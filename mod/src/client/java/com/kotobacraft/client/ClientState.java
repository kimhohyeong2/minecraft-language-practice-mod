package com.kotobacraft.client;

import com.kotobacraft.core.srs.PlayerKotobaState;

/** Client mirror of the server-synced learning state. */
public final class ClientState {
    private static volatile PlayerKotobaState state = new PlayerKotobaState();

    private ClientState() {}

    public static PlayerKotobaState get() {
        return state;
    }

    public static void set(PlayerKotobaState s) {
        state = s == null ? new PlayerKotobaState() : s;
    }
}
