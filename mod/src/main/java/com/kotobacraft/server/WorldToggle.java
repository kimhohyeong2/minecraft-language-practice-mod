package com.kotobacraft.server;

import com.kotobacraft.KotobaCraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Whether KotobaCraft runs in the current world/server. Stored per world in {@code <world>/kotobacraft/world.json};
 * a world without that file has the mod switched off, so it only affects worlds/servers you turn it on in.
 * The flag is also mirrored on the client (from {@code WorldStatus}) so client-side seal checks agree.
 */
public final class WorldToggle {
    private static volatile boolean enabled;
    private static Path file;

    private WorldToggle() {}

    public static boolean enabled() {
        return enabled;
    }

    /** Client mirror of the server flag. */
    public static void setMirror(boolean value) {
        enabled = value;
    }

    public static synchronized void load(Path worldRoot) {
        file = worldRoot.resolve("kotobacraft").resolve("world.json");
        boolean value = false;
        try {
            if (Files.isRegularFile(file)) value = Files.readString(file, StandardCharsets.UTF_8).replace(" ", "").contains("\"enabled\":true");
        } catch (IOException e) {
            KotobaCraft.LOGGER.warn("Could not read {}: {}", file, e.toString());
        }
        enabled = value;
        KotobaCraft.LOGGER.info("KotobaCraft is {} in this world", value ? "ON" : "OFF");
    }

    public static synchronized void set(boolean value) {
        enabled = value;
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\n  \"enabled\": " + value + "\n}\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            KotobaCraft.LOGGER.warn("Could not save {}: {}", file, e.toString());
        }
    }

    public static synchronized void unload() {
        enabled = false;
        file = null;
    }
}
