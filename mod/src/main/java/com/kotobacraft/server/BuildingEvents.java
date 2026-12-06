package com.kotobacraft.server;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Building helpers (creative and survival): a word challenge for a placed block that is due/new (at most one per 45 s),
 * otherwise a building phrase (lexicon_building.json) for what is being built — colors, height, doors, windows, stairs,
 * positions, finishing a build. Observes placement only (never cancels or changes it).
 */
final class BuildingEvents {
    static final String PREFIX = "kotoba:phrase/build_";
    static final long PLACE_WORD_COOLDOWN_MS = 45_000L;
    static final long PHRASE_COOLDOWN_MS = 60_000L;
    /** A pause longer than this starts a new building session. */
    static final long SESSION_GAP_MS = 300_000L;
    /** "Done!" is said after this long without placing, for a build of at least {@link #SMALL_BUILD} blocks. */
    static final long DONE_IDLE_MS = 30_000L;
    static final int SMALL_BUILD = 8, DONE_BUILD = 32, HOUSE_BUILD = 64, BIG_BUILD = 160, ROOM_BUILD = 16;
    static final int HIGH_DY = 10, ROOF_DY = 4;
    static final double POSITION_CHANCE = 0.3;

    private record Pending(BlockPos a, BlockState aBefore, BlockPos b, BlockState bBefore, Block block, String itemId) {}

    private static final class Session {
        Pending pending;
        long lastWordMs, lastPhraseMs, lastPlaceMs;
        int placed, startY, maxDy;
        boolean roomSaid, houseSaid, bigSaid, doneSaid, highToggle;
        String lastHeld = "";
    }

    private BuildingEvents() {}

    /**
     * @param word   starts a word challenge for the placed block's item if it is due/new and the player is idle
     * @param phrase starts a building phrase (full id) if the player is idle and the phrase is off its 10-minute cooldown
     */
    static void register(Predicate<ServerPlayer> participates, BiPredicate<ServerPlayer, String> word,
                         BiPredicate<ServerPlayer, String> phrase) {
        Map<UUID, Session> sessions = new HashMap<>();
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> sessions.remove(handler.getPlayer().getUUID()));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            ItemStack stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof BlockItem bi)) return InteractionResult.PASS;
            BlockPos a = hit.getBlockPos();
            BlockPos b = a.relative(hit.getDirection());
            sessions.computeIfAbsent(sp.getUUID(), k -> new Session()).pending =
                    new Pending(a, level.getBlockState(a), b, level.getBlockState(b), bi.getBlock(), ItemUtil.id(stack));
            return InteractionResult.PASS;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            long now = System.currentTimeMillis();
            boolean slow = server.getTickCount() % 10 == 0;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                Session s = sessions.get(p.getUUID());
                if (s == null) continue;
                Pending pd = s.pending;
                s.pending = null;
                if (!participates.test(p) || !p.isAlive()) continue;
                if (pd != null) {
                    BlockPos placed = placedAt(p, pd);
                    if (placed != null) onPlaced(p, s, placed, pd, now, word, phrase);
                }
                if (slow) idle(p, s, now, phrase);
            }
        });
    }

    private static BlockPos placedAt(ServerPlayer p, Pending pd) {
        BlockState a = p.level().getBlockState(pd.a), b = p.level().getBlockState(pd.b);
        if (b.getBlock() == pd.block && b != pd.bBefore) return pd.b;
        if (a.getBlock() == pd.block && a != pd.aBefore) return pd.a;
        return null;
    }

    private static void onPlaced(ServerPlayer p, Session s, BlockPos pos, Pending pd, long now,
                                 BiPredicate<ServerPlayer, String> word, BiPredicate<ServerPlayer, String> phrase) {
        if (s.placed == 0 || now - s.lastPlaceMs > SESSION_GAP_MS) {
            s.placed = 0;
            s.startY = pos.getY();
            s.maxDy = 0;
            s.roomSaid = s.houseSaid = s.bigSaid = s.doneSaid = false;
        }
        s.lastPlaceMs = now;
        s.placed++;
        int dy = pos.getY() - s.startY;
        s.maxDy = Math.max(s.maxDy, dy);
        s.doneSaid = false;

        if (now - s.lastWordMs >= PLACE_WORD_COOLDOWN_MS && word.test(p, pd.itemId)) {
            s.lastWordMs = now;
            return;
        }
        if (now - s.lastPhraseMs < PHRASE_COOLDOWN_MS) return;

        String path = BuiltInRegistries.BLOCK.getKey(pd.block).getPath();
        List<String> c = new ArrayList<>();
        String kind = shapeKind(path);
        if ("door".equals(kind)) c.add("doa");
        if ("window".equals(kind)) { c.add("mado_wo_tsukeyou"); c.add("marui"); }
        if (("stairs".equals(kind) || "slab".equals(kind)) && dy >= ROOF_DY) c.add("yane_wo_tsukurou");
        if ("stairs".equals(kind)) c.add("koko_ni_kaidan_wo_okou");
        if (dy >= HIGH_DY) {
            s.highToggle = !s.highToggle;
            c.add(s.highToggle ? "mou_sukoshi_takaku_shiyou" : "takai");
            c.add(s.highToggle ? "takai" : "mou_sukoshi_takaku_shiyou");
        }
        if (s.placed >= HOUSE_BUILD && !s.houseSaid) c.add("ie_wo_tateyou");
        if (s.placed >= BIG_BUILD && !s.bigSaid) c.add("ookii");
        if (s.placed >= ROOM_BUILD && !s.roomSaid) c.add("shikakui");
        String color = colorPhrase(path);
        if (color != null) c.add(color);
        String nb = neighborPhrase(p, pos, pd.block);
        if (nb != null) c.add(nb);
        if (p.getRandom().nextDouble() < POSITION_CHANCE) {
            var look = p.getLookAngle();
            String rel = relativePhrase(pos.getX() + 0.5 - p.getX(), pos.getY() + 0.5 - p.getEyeY(),
                    pos.getZ() + 0.5 - p.getZ(), look.x, look.z);
            if (rel != null) c.add(rel);
        }
        for (String id : c) {
            if (phrase.test(p, PREFIX + id)) {
                s.lastPhraseMs = now;
                if (id.equals("ie_wo_tateyou")) s.houseSaid = true;
                if (id.equals("ookii")) s.bigSaid = true;
                if (id.equals("shikakui")) s.roomSaid = true;
                return;
            }
        }
    }

    /** Between placements: picking up a door mid-build, or a finished build after a short pause. */
    private static void idle(ServerPlayer p, Session s, long now, BiPredicate<ServerPlayer, String> phrase) {
        String held = ItemUtil.id(p.getMainHandItem());
        boolean newHeld = !held.equals(s.lastHeld);
        s.lastHeld = held;
        boolean building = s.placed > 0 && now - s.lastPlaceMs < SESSION_GAP_MS;
        if (!building || now - s.lastPhraseMs < PHRASE_COOLDOWN_MS) return;
        if (newHeld && "door".equals(shapeKind(held.substring(held.indexOf(':') + 1)))
                && phrase.test(p, PREFIX + "doa_wa_doko_ni_shiyou")) {
            s.lastPhraseMs = now;
            return;
        }
        if (!s.doneSaid && s.placed >= SMALL_BUILD && now - s.lastPlaceMs >= DONE_IDLE_MS) {
            for (String id : donePhrases(s.placed, s.maxDy)) {
                if (phrase.test(p, PREFIX + id)) {
                    s.lastPhraseMs = now;
                    s.doneSaid = true;
                    return;
                }
            }
        }
    }

    private static String neighborPhrase(ServerPlayer p, BlockPos pos, Block block) {
        boolean any = false;
        for (Direction d : new Direction[]{Direction.EAST, Direction.SOUTH}) {
            boolean one = p.level().getBlockState(pos.relative(d)).getBlock() == block;
            boolean other = p.level().getBlockState(pos.relative(d.getOpposite())).getBlock() == block;
            if (one && other) return "mannaka";
            any |= one || other;
        }
        return any ? "tonari" : null;
    }

    // ------------------------------------------------------------------ pure helpers (unit tested)

    /** "door", "window", "stairs", "slab" or null for a block/item path. */
    static String shapeKind(String path) {
        if (path == null) return null;
        if (path.endsWith("_door")) return "door";
        if (path.equals("glass") || path.equals("glass_pane") || path.endsWith("_stained_glass")
                || path.endsWith("_stained_glass_pane")) return "window";
        if (path.endsWith("_stairs")) return "stairs";
        if (path.endsWith("_slab")) return "slab";
        return null;
    }

    private static final String[] COLOR_SUFFIXES = {"_wool", "_carpet", "_concrete", "_concrete_powder", "_terracotta",
            "_glazed_terracotta", "_stained_glass", "_stained_glass_pane"};
    private static final String[][] COLORS = {{"red_", "akai"}, {"blue_", "aoi"}, {"white_", "shiroi"},
            {"black_", "kuroi"}, {"green_", "midori"}, {"yellow_", "kiiroi"}};

    /** Color phrase id (without prefix) for a colored building block (wool, concrete, terracotta, stained glass...). */
    static String colorPhrase(String path) {
        if (path == null) return null;
        boolean colored = false;
        for (String suf : COLOR_SUFFIXES) colored |= path.endsWith(suf);
        if (!colored) return null;
        for (String[] c : COLORS) if (path.startsWith(c[0])) return c[1];
        return null;
    }

    /**
     * Position of the placed block relative to the player: {@code dx,dy,dz} from the eyes to the block center,
     * {@code lookX,lookZ} the horizontal look direction. Above/below win over the horizontal directions.
     */
    static String relativePhrase(double dx, double dy, double dz, double lookX, double lookZ) {
        if (dy > 0.5) return "ue";
        if (dy < -2.5) return "shita";
        double len = Math.sqrt(lookX * lookX + lookZ * lookZ);
        if (len < 1e-3 || dx * dx + dz * dz < 0.25) return null;
        double fx = lookX / len, fz = lookZ / len;
        double fwd = dx * fx + dz * fz;
        double right = dx * -fz + dz * fx;
        if (fwd >= Math.abs(right)) return "mae";
        if (fwd <= -Math.abs(right)) return "ushiro";
        return right > 0 ? "migi" : "hidari";
    }

    /** Phrases to try (in order) when a build is finished. */
    static List<String> donePhrases(int placed, int maxDy) {
        List<String> out = new ArrayList<>();
        if (placed < DONE_BUILD) out.add("chiisai");
        else if (maxDy >= 1 && maxDy <= 2) out.add("hikui");
        out.add("dekita_kirei_da_ne");
        return out;
    }
}
