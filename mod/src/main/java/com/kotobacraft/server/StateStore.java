package com.kotobacraft.server;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.core.srs.PlayerKotobaState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/** Persists {@link PlayerKotobaState} as JSON under {@code <world>/kotobacraft/players/<uuid>.json}. */
public final class StateStore {
    private final Path dir;

    public StateStore(Path worldRoot) {
        this.dir = worldRoot.resolve("kotobacraft").resolve("players");
    }

    public PlayerKotobaState load(UUID uuid) {
        Path f = dir.resolve(uuid + ".json");
        if (!Files.isRegularFile(f)) return new PlayerKotobaState();
        try {
            return PlayerKotobaState.fromJson(Files.readString(f, StandardCharsets.UTF_8));
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("Could not read KotobaCraft state {}: {}", f, e.toString());
            return new PlayerKotobaState();
        }
    }

    public void save(UUID uuid, PlayerKotobaState state) {
        try {
            Files.createDirectories(dir);
            Path f = dir.resolve(uuid + ".json");
            Path tmp = dir.resolve(uuid + ".json.tmp");
            Files.writeString(tmp, state.toJson(), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            KotobaCraft.LOGGER.warn("Could not save KotobaCraft state for {}: {}", uuid, e.toString());
        }
    }
}
