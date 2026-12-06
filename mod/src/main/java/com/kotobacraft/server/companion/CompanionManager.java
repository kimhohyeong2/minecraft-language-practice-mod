package com.kotobacraft.server.companion;

import com.google.gson.reflect.TypeToken;
import com.kotobacraft.KotobaCraft;
import com.kotobacraft.core.Json;
import com.kotobacraft.network.KotobaPayloads.ChallengeStart;
import com.kotobacraft.server.ItemUtil;
import com.kotobacraft.server.WorldToggle;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One companion (ユキ) per participating player: spawns it without commands, keeps it next to the owner across
 * death / dimension changes, removes it when the player turns "동료 표시" off or the world is switched off,
 * and feeds gameplay moments to {@link CompanionTalk}.
 * Owner → companion UUIDs are kept in {@code <world>/kotobacraft/companions.json}; any companion entity whose
 * UUID is not the registered one for its owner removes itself (no duplicates after chunk reloads).
 */
public final class CompanionManager {
    /** Wait this long after joining before spawning a new one, so the saved companion's chunk can load first. */
    private static final int JOIN_GRACE_TICKS = 100;
    private static final float LOW_HP = 6.0f;
    private static final long HURT_COOLDOWN_MS = 60_000L;

    private static final Map<UUID, UUID> COMPANIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> WANTED = new ConcurrentHashMap<>();
    private static final Map<UUID, Tracker> TRACKERS = new HashMap<>();
    private static Path file;
    private static boolean dirty;

    private static final class Tracker {
        final int joinTick;
        Boolean night;
        int diamonds = -1;
        boolean low;
        long lastHurtMs;
        final BuildTracker build = new BuildTracker();
        PendingPlace pending;

        Tracker(int joinTick) {
            this.joinTick = joinTick;
        }
    }

    private record PendingPlace(Level level, BlockPos a, BlockPos b, Block block, boolean hadA, boolean hadB) {}

    private CompanionManager() {}

    public static void init() {
        CompanionEntities.register();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> load(server.getWorldPath(LevelResource.ROOT)));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            save();
            COMPANIONS.clear();
            WANTED.clear();
            TRACKERS.clear();
            file = null;
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                TRACKERS.put(handler.getPlayer().getUUID(), new Tracker(server.getTickCount())));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> TRACKERS.remove(handler.getPlayer().getUUID()));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> bringBack(newPlayer));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
            bringBack(player);
            if (destination.dimension().equals(Level.NETHER)) moment(player, "nether");
            else if (destination.dimension().equals(Level.END)) moment(player, "end");
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!level.isClientSide() && player instanceof ServerPlayer sp
                    && player.getItemInHand(hand).getItem() instanceof BlockItem bi) {
                Tracker t = TRACKERS.get(sp.getUUID());
                if (t != null) {
                    BlockPos a = hit.getBlockPos(), b = a.relative(hit.getDirection());
                    Block block = bi.getBlock();
                    t.pending = new PendingPlace(level, a, b, block, level.getBlockState(a).is(block), level.getBlockState(b).is(block));
                }
            }
            return InteractionResult.PASS;
        });
        ServerTickEvents.END_SERVER_TICK.register(CompanionManager::tick);
    }

    /** From the player's synced settings ({@code KotobaConfig.companion}). */
    public static void setWanted(ServerPlayer p, boolean wanted) {
        Boolean before = WANTED.put(p.getUUID(), wanted);
        if (!wanted && (before == null || before)) remove(p);
    }

    static boolean isRegistered(CompanionEntity e) {
        if (e.owner() == null) return false;
        UUID id = COMPANIONS.get(e.owner());
        return id != null && id.equals(e.getUUID());
    }

    // ------------------------------------------------------------------ tick

    private static void tick(MinecraftServer server) {
        int tc = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Tracker t = TRACKERS.get(p.getUUID());
            if (t == null) continue;
            CompanionEntity c = find(server, p.getUUID());
            if (!shouldHave(p)) {
                if (c != null && (!WorldToggle.enabled() || !WANTED.getOrDefault(p.getUUID(), true))) remove(p);
                t.pending = null;
                continue;
            }
            if (c == null) {
                if (tc - t.joinTick >= JOIN_GRACE_TICKS && p.isAlive() && tc % 20 == 0) spawn(p);
                t.pending = null;
                continue;
            }
            if (c.level() != p.level() && p.isAlive() && tc % 20 == 0) {
                c = bringBack(p);
                if (c == null) continue;
            }
            checkPlace(p, c, t);
            if (tc % 20 == 0) {
                CompanionTalk.tick(p, c);
                scanMoments(p, c, t);
            }
        }
        if (dirty && tc % 200 == 0) save();
    }

    private static boolean shouldHave(ServerPlayer p) {
        return WorldToggle.enabled() && WANTED.getOrDefault(p.getUUID(), true) && !p.isSpectator()
                && ServerPlayNetworking.canSend(p, ChallengeStart.TYPE);
    }

    private static void scanMoments(ServerPlayer p, CompanionEntity c, Tracker t) {
        Level level = p.level();
        if (level.dimension().equals(Level.OVERWORLD)) {
            long time = Math.floorMod(level.getOverworldClockTime(), 24_000L);
            boolean night = time >= 12_500 && time < 23_000;
            if (t.night != null && night != t.night) CompanionTalk.onMoment(p, c, night ? "night" : "morning");
            t.night = night;
        } else {
            t.night = null;
        }
        int diamonds = ItemUtil.countAll(p.getInventory()).getOrDefault("minecraft:diamond", 0);
        if (t.diamonds >= 0 && diamonds > t.diamonds) CompanionTalk.onMoment(p, c, "diamond");
        t.diamonds = diamonds;
        boolean low = p.isAlive() && p.getHealth() <= LOW_HP;
        long now = System.currentTimeMillis();
        if (low && !t.low && now - t.lastHurtMs > HURT_COOLDOWN_MS) {
            t.lastHurtMs = now;
            CompanionTalk.onMoment(p, c, "hurt");
        }
        t.low = low;
    }

    private static void checkPlace(ServerPlayer p, CompanionEntity c, Tracker t) {
        PendingPlace pp = t.pending;
        if (pp == null) return;
        t.pending = null;
        BlockPos placed = null;
        if (!pp.hadB() && pp.level().getBlockState(pp.b()).is(pp.block())) placed = pp.b();
        else if (!pp.hadA() && pp.level().getBlockState(pp.a()).is(pp.block())) placed = pp.a();
        if (placed == null) return;
        String key = t.build.onPlace(placed.getX(), placed.getY(), placed.getZ(), System.currentTimeMillis());
        if (key != null) CompanionTalk.onMoment(p, c, key);
    }

    private static void moment(ServerPlayer p, String key) {
        CompanionEntity c = find(p.level().getServer(), p.getUUID());
        if (c != null && shouldHave(p)) CompanionTalk.onMoment(p, c, key);
    }

    // ------------------------------------------------------------------ spawn / find / remove

    static CompanionEntity find(MinecraftServer server, UUID owner) {
        UUID id = COMPANIONS.get(owner);
        if (id == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            Entity e = level.getEntity(id);
            if (e instanceof CompanionEntity c && c.isAlive()) return c;
        }
        return null;
    }

    private static CompanionEntity spawn(ServerPlayer p) {
        ServerLevel level = p.level();
        CompanionEntity c = CompanionEntities.COMPANION.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (c == null) return null;
        c.setOwner(p.getUUID());
        c.snapTo(p.getX(), p.getY(), p.getZ(), p.getYRot(), 0.0f);
        COMPANIONS.put(p.getUUID(), c.getUUID());
        dirty = true;
        c.teleportNear(p);
        if (!level.addFreshEntity(c)) {
            COMPANIONS.remove(p.getUUID());
            return null;
        }
        return c;
    }

    /** After respawn / dimension change: bring the companion next to the player (re-creating it in a new dimension). */
    private static CompanionEntity bringBack(ServerPlayer p) {
        CompanionEntity c = find(p.level().getServer(), p.getUUID());
        if (c == null) return null;
        if (!shouldHave(p)) return c;
        if (c.level() == p.level()) {
            c.teleportNear(p);
            return c;
        }
        c.discard();
        COMPANIONS.remove(p.getUUID());
        return spawn(p);
    }

    private static void remove(ServerPlayer p) {
        CompanionEntity c = find(p.level().getServer(), p.getUUID());
        if (c != null) c.discard();
        if (COMPANIONS.remove(p.getUUID()) != null) dirty = true;
    }

    // ------------------------------------------------------------------ persistence

    private static void load(Path worldRoot) {
        file = worldRoot.resolve("kotobacraft").resolve("companions.json");
        COMPANIONS.clear();
        try {
            if (Files.isRegularFile(file)) {
                Map<String, String> m = Json.PRETTY.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, String>>() {}.getType());
                if (m != null) m.forEach((k, v) -> COMPANIONS.put(UUID.fromString(k), UUID.fromString(v)));
            }
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("Could not read {}: {}", file, e.toString());
        }
        dirty = false;
    }

    private static void save() {
        if (file == null) return;
        try {
            Map<String, String> m = new HashMap<>();
            COMPANIONS.forEach((k, v) -> m.put(k.toString(), v.toString()));
            Files.createDirectories(file.getParent());
            Files.writeString(file, Json.PRETTY.toJson(m), StandardCharsets.UTF_8);
            dirty = false;
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("Could not save {}: {}", file, e.toString());
        }
    }
}
