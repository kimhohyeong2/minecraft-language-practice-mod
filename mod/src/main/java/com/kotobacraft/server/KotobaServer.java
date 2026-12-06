package com.kotobacraft.server;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.core.challenge.Challenge;
import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.challenge.ChallengeQueue;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Options.ProtectMode;
import com.kotobacraft.core.lexicon.Lexicon;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.reward.BuffSpec;
import com.kotobacraft.core.reward.RewardPlanner;
import com.kotobacraft.core.srs.PlayerKotobaState;
import com.kotobacraft.core.srs.ResultOutcome;
import com.kotobacraft.core.srs.SrsMath;
import com.kotobacraft.core.srs.Tier;
import com.kotobacraft.network.KotobaPayloads.ChallengeEnd;
import com.kotobacraft.network.KotobaPayloads.ChallengeResult;
import com.kotobacraft.network.KotobaPayloads.ChallengeStart;
import com.kotobacraft.network.KotobaPayloads.ClientSettings;
import com.kotobacraft.network.KotobaPayloads.SetWorldEnabled;
import com.kotobacraft.network.KotobaPayloads.StateSync;
import com.kotobacraft.network.KotobaPayloads.WorldStatus;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Server-side trigger manager & consequence engine.
 * <ul>
 *   <li>Pickup / craft / inventory-add triggers (inventory diff, so it is version-independent and needs no mixin)</li>
 *   <li>Hold (hotbar switch) and use (right click / mine / attack) refresher triggers for due words</li>
 *   <li>One active challenge per player + de-duplicated queue (max 3)</li>
 *   <li>Fail → vanish (or SEAL for valuable gear), pass → mastery/XP/combo, perfect → contextual buffs & fever</li>
 *   <li>Random events: mob shout, lucky treasure, villager haggle</li>
 * </ul>
 */
public final class KotobaServer {
    /** Extra server-side time over the client time limit to allow for sidecar evaluation latency + retries. */
    public static final long GRACE_MS = 6_000L;
    public static final int SHOUT_TIME_LIMIT_SEC = 7;
    public static final String LUCKY_ID = "kotobacraft:event/lucky_treasure";
    public static final String HAGGLE_ID = "kotobacraft:event/haggle";
    public static final String SHOUT_GENERIC_ID = "kotobacraft:event/shout_generic";
    private static final Set<String> SHOUT_MOBS = Set.of("minecraft:creeper", "minecraft:zombie", "minecraft:skeleton",
            "minecraft:enderman", "minecraft:spider", "minecraft:husk", "minecraft:stray", "minecraft:drowned",
            "minecraft:cave_spider", "minecraft:zombie_villager");

    static final class PlayerSession {
        final UUID uuid;
        final PlayerKotobaState state;
        final ChallengeQueue queue = new ChallengeQueue();
        Map<String, Integer> lastCounts;
        String lastHeldId = "";
        int lastHeldSlot = -1;
        KotobaConfig settings;
        long lastShoutMs;
        long lastHaggleMs;
        long lastLuckyMs;

        PlayerSession(UUID uuid, PlayerKotobaState state, KotobaConfig settings) {
            this.uuid = uuid;
            this.state = state;
            this.settings = settings;
        }
    }

    private static final Map<UUID, PlayerSession> SESSIONS = new ConcurrentHashMap<>();
    private static final AtomicLong IDS = new AtomicLong(System.currentTimeMillis() % 100_000 * 1000);
    private static StateStore store;
    private static long tickCount;

    private KotobaServer() {}

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            store = new StateStore(server.getWorldPath(LevelResource.ROOT));
            WorldToggle.load(server.getWorldPath(LevelResource.ROOT));
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            SESSIONS.values().forEach(KotobaServer::save);
            SESSIONS.clear();
            WorldToggle.unload();
        });
        ServerPlayNetworking.registerGlobalReceiver(SetWorldEnabled.TYPE, (payload, ctx) -> {
            ServerPlayer p = ctx.player();
            if (!canToggle(p)) {
                p.sendSystemMessage(Component.literal("[言霊] 월드 주인이나 OP만 켜고 끌 수 있어요."));
                return;
            }
            setEnabled(p.level().getServer(), payload.enabled(), p.getName().getString());
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> dispatcher.register(Commands.literal("kotoba")
                .then(Commands.literal("on").executes(c -> toggleCommand(c.getSource(), true)))
                .then(Commands.literal("off").executes(c -> toggleCommand(c.getSource(), false)))
                .then(StatsCommand.node(uuid -> { PlayerSession s = SESSIONS.get(uuid); return s == null ? null : s.state; }))
                .executes(c -> {
                    c.getSource().sendSuccess(() -> Component.literal("[言霊] 이 월드에서 KotobaCraft: "
                            + (WorldToggle.enabled() ? "켜짐" : "꺼짐") + "  (/kotoba on · /kotoba off)"), false);
                    return 1;
                })));
        ShopCommand.register(SESSIONS::get, (p, s) -> { save(s); sync(p, s); });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> onJoin(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> onLeave(handler.getPlayer()));
        EverydayEvents.register(KotobaServer::participates, (p, id) -> {
            PlayerSession s = SESSIONS.get(p.getUUID());
            if (s == null || s.queue.active() != null || s.queue.waitingCount() != 0 || !KotobaCraft.lexicon().contains(id)) return false;
            long now = System.currentTimeMillis();
            var record = s.state.record(id);
            if (now - record.lastSeenMs < 600_000L) return false;
            offer(s, ChallengeKind.EVERYDAY, id, null, 0, -1, false);
            startNext(p, s, now);
            record.lastSeenMs = now;
            return true;
        });
        ServerTickEvents.END_SERVER_TICK.register(KotobaServer::tick);
        VerbReview.register(KotobaServer::participates,
                p -> { PlayerSession s = SESSIONS.get(p.getUUID()); return s == null ? null : s.state; },
                p -> { PlayerSession s = SESSIONS.get(p.getUUID()); return s == null || s.queue.active() != null || s.queue.waitingCount() != 0; },
                (p, id) -> {
                    PlayerSession s = SESSIONS.get(p.getUUID());
                    if (s == null || !KotobaCraft.lexicon().contains(id)) return false;
                    offer(s, ChallengeKind.EVERYDAY, id, null, 0, -1, false);
                    startNext(p, s, System.currentTimeMillis());
                    return true;
                });

        ServerPlayNetworking.registerGlobalReceiver(ChallengeResult.TYPE, (payload, ctx) -> onResult(ctx.player(), payload));
        ServerPlayNetworking.registerGlobalReceiver(ClientSettings.TYPE, (payload, ctx) -> {
            PlayerSession s = SESSIONS.get(ctx.player().getUUID());
            if (s == null) return;
            try {
                s.settings = KotobaConfig.fromJson(payload.json());
                com.kotobacraft.server.companion.CompanionManager.setWanted(ctx.player(), s.settings.companion); // companion (N1)
            } catch (Exception e) {
                KotobaCraft.LOGGER.warn("Bad client settings from {}: {}", ctx.player().getName().getString(), e.toString());
            }
        });

        UseItemCallback.EVENT.register((player, level, hand) -> {
            var equipment = player.getItemInHand(hand).get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
            if (equipment != null && equipment.swappable()) {
                ItemStack worn = player.getItemBySlot(equipment.slot());
                if (ItemUtil.isLocked(worn)) {
                    if (player instanceof ServerPlayer sp) requestUnseal(sp, worn);
                    return InteractionResult.FAIL;
                }
            }
            return onUse(player, level, hand);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            InteractionResult r = onUse(player, level, hand);
            if (r == InteractionResult.PASS && !level.isClientSide() && player instanceof ServerPlayer sp) {
                String block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(hit.getBlockPos()).getBlock()).getPath();
                if (block.contains("chest") || block.equals("barrel")) maybeLucky(sp);
            }
            return r;
        });
        AttackBlockCallback.EVENT.register((player, level, hand, pos, dir) -> onUse(player, level, hand));
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> onUse(player, level, hand));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            InteractionResult r = onUse(player, level, hand);
            if (r == InteractionResult.PASS && !level.isClientSide() && player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND) {
                String type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
                if (type.equals("minecraft:villager") || type.equals("minecraft:wandering_trader")) maybeHaggle(sp);
            }
            return r;
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return;
            String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            if (path.endsWith("_ore") || path.equals("ancient_debris")) maybeLucky(sp);
        });
        // ---- B1: building (block placement word challenge + building phrases), creative and survival ----
        BuildingEvents.register(KotobaServer::participates,
                (p, itemId) -> {
                    PlayerSession s = SESSIONS.get(p.getUUID());
                    long now = System.currentTimeMillis();
                    if (s == null || s.queue.active() != null || s.queue.waitingCount() != 0 || !teachable(itemId)
                            || !s.state.shouldTrigger(itemId, now)) return false;
                    ChallengeKind kind = s.state.level(itemId) >= 1 ? ChallengeKind.REFRESHER : ChallengeKind.PICKUP;
                    offer(s, kind, itemId, itemId, 1, p.getInventory().getSelectedSlot(), false);
                    startNext(p, s, now);
                    return s.queue.active() != null;
                },
                (p, id) -> {
                    PlayerSession s = SESSIONS.get(p.getUUID());
                    if (s == null || s.queue.active() != null || s.queue.waitingCount() != 0 || !KotobaCraft.lexicon().contains(id)) return false;
                    long now = System.currentTimeMillis();
                    var record = s.state.record(id);
                    if (now - record.lastSeenMs < 600_000L) return false;
                    offer(s, ChallengeKind.EVERYDAY, id, null, 0, -1, false);
                    startNext(p, s, now);
                    record.lastSeenMs = now;
                    return true;
                });
        // ---- end B1 ----
    }

    // ------------------------------------------------------------------ lifecycle

    /** Singleplayer/LAN host, operators, and the server console may switch the mod. */
    private static boolean canToggle(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        return server.isSingleplayerOwner(p.nameAndId()) || server.getPlayerList().isOp(p.nameAndId());
    }

    private static int toggleCommand(net.minecraft.commands.CommandSourceStack src, boolean on) {
        ServerPlayer p = src.getPlayer();
        if (p != null && !canToggle(p)) {
            src.sendFailure(Component.literal("[言霊] 월드 주인이나 OP만 켜고 끌 수 있어요."));
            return 0;
        }
        setEnabled(src.getServer(), on, p == null ? "서버" : p.getName().getString());
        return 1;
    }

    private static void setEnabled(MinecraftServer server, boolean on, String by) {
        if (WorldToggle.enabled() == on) {
            sendStatusAll(server);
            return;
        }
        WorldToggle.set(on);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerSession s = SESSIONS.get(p.getUUID());
            if (s == null) continue;
            if (!on) {
                Challenge active = s.queue.active();
                if (active != null) resolve(p, s, active, Tier.SKIPPED, false, "");
                s.queue.clear();
            }
            s.lastCounts = ItemUtil.countAll(p.getInventory());
            s.lastHeldId = ItemUtil.id(p.getMainHandItem());
            p.sendSystemMessage(Component.literal("[言霊] " + by + " 님이 이 월드에서 KotobaCraft를 " + (on ? "켰어요." : "껐어요.")));
        }
        sendStatusAll(server);
    }

    private static void sendStatusAll(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) sendStatus(p);
    }

    private static void sendStatus(ServerPlayer p) {
        if (ServerPlayNetworking.canSend(p, WorldStatus.TYPE)) ServerPlayNetworking.send(p, new WorldStatus(WorldToggle.enabled(), canToggle(p)));
    }

    private static void onJoin(ServerPlayer p) {
        if (store == null) store = new StateStore(p.level().getServer().getWorldPath(LevelResource.ROOT));
        PlayerSession s = new PlayerSession(p.getUUID(), store.load(p.getUUID()), KotobaCraft.config().copy());
        s.lastCounts = ItemUtil.countAll(p.getInventory());
        s.lastHeldId = ItemUtil.id(p.getMainHandItem());
        SESSIONS.put(p.getUUID(), s);
        sync(p, s);
        sendStatus(p);
        if (!WorldToggle.enabled() && canToggle(p) && ServerPlayNetworking.canSend(p, ChallengeStart.TYPE)) {
            p.sendSystemMessage(Component.literal("[言霊] 이 월드에선 KotobaCraft가 꺼져 있어요. 켜려면 U 설정 → \"이 월드에서 켜기\" 또는 /kotoba on"));
        }
    }

    private static void onLeave(ServerPlayer p) {
        PlayerSession s = SESSIONS.remove(p.getUUID());
        if (s != null) save(s);
    }

    private static void save(PlayerSession s) {
        if (store != null) store.save(s.uuid, s.state);
    }

    private static void sync(ServerPlayer p, PlayerSession s) {
        if (ServerPlayNetworking.canSend(p, StateSync.TYPE)) ServerPlayNetworking.send(p, new StateSync(s.state.toCompactJson()));
    }

    private static boolean participates(ServerPlayer p) {
        // Creative builders take part too (B1: no item loss there, and no inventory/hotbar-scan triggers).
        return WorldToggle.enabled() && !p.isSpectator() && ServerPlayNetworking.canSend(p, ChallengeStart.TYPE);
    }

    // ------------------------------------------------------------------ tick

    private static long lastTickMs;

    private static void tick(MinecraftServer server) {
        tickCount++;
        long now = System.currentTimeMillis();
        long gap = lastTickMs == 0 ? 0 : now - lastTickMs;
        lastTickMs = now;
        if (gap > 1_000) {
            // The integrated server was paused (or lagged): don't let the pause eat the challenge time.
            for (PlayerSession s : SESSIONS.values()) {
                Challenge a = s.queue.active();
                if (a != null) a.deadlineMs += gap;
            }
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerSession s = SESSIONS.get(p.getUUID());
            if (s == null) continue;
            if (!participates(p)) {
                s.lastCounts = ItemUtil.countAll(p.getInventory());
                continue;
            }
            if (p.isCreative()) {
                // Creative menu picks would spam: only block placement (BuildingEvents) asks words here.
                if (tickCount % 4 == 0) s.lastCounts = ItemUtil.countAll(p.getInventory());
                s.lastHeldId = ItemUtil.id(p.getMainHandItem());
                s.lastHeldSlot = p.getInventory().getSelectedSlot();
            } else {
                if (tickCount % 4 == 0) scanInventory(p, s, now);
                if (tickCount % 5 == 0) scanHeld(p, s, now);
            }
            if (tickCount % 20 == 0) scanMobs(p, s, now);
            Challenge active = s.queue.active();
            if (active != null && now > active.deadlineMs + GRACE_MS) resolve(p, s, active, Tier.TIMEOUT, likelyPhrase(s, active), "");
            if (s.queue.active() == null) startNext(p, s, now);
        }
    }

    /** Pickup / craft / any inventory add: per-item count increase. */
    private static void scanInventory(ServerPlayer p, PlayerSession s, long now) {
        Map<String, Integer> counts = ItemUtil.countAll(p.getInventory());
        Lexicon lex = KotobaCraft.lexicon();
        if (s.lastCounts != null) {
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                int prev = s.lastCounts.getOrDefault(e.getKey(), 0);
                int delta = e.getValue() - prev;
                if (delta > 0 && teachable(e.getKey()) && s.state.shouldTrigger(e.getKey(), now)) {
                    offer(s, ChallengeKind.PICKUP, e.getKey(), e.getKey(), delta, -1, false);
                }
            }
        }
        s.lastCounts = counts;
    }

    /** Anti-forgetfulness: switching the hotbar to a due (or sealed) item triggers a refresher. */
    private static void scanHeld(ServerPlayer p, PlayerSession s, long now) {
        Inventory inv = p.getInventory();
        ItemStack held = p.getMainHandItem();
        String id = ItemUtil.id(held);
        int slot = inv.getSelectedSlot();
        if (id.equals(s.lastHeldId) && slot == s.lastHeldSlot) return;
        s.lastHeldId = id;
        s.lastHeldSlot = slot;
        if (!id.isEmpty()) checkHeld(s, held, id, slot, now);
    }

    private static void checkHeld(PlayerSession s, ItemStack held, String id, int slot, long now) {
        if (!teachable(id)) return;
        if (ItemUtil.isSealed(held)) {
            offer(s, ChallengeKind.SEALED, id, id, held.getCount(), slot, false);
        } else if (s.state.shouldTrigger(id, now)) {
            ChallengeKind kind = s.state.level(id) >= 1 ? ChallengeKind.REFRESHER : ChallengeKind.PICKUP;
            offer(s, kind, id, id, held.getCount(), slot, false);
        }
    }

    /** Right click / mine / attack: sealed items are blocked; due items trigger a refresher (action continues). */
    private static InteractionResult onUse(Player player, Level level, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.isEmpty()) return InteractionResult.PASS;
        boolean sealed = ItemUtil.isLocked(stack);
        if (!level.isClientSide() && player instanceof ServerPlayer sp && participates(sp) && !sp.isCreative()) {
            PlayerSession s = SESSIONS.get(sp.getUUID());
            if (s != null) {
                int slot = hand == InteractionHand.MAIN_HAND ? sp.getInventory().getSelectedSlot() : -1;
                checkHeld(s, stack, ItemUtil.id(stack), slot, System.currentTimeMillis());
            }
        }
        if (sealed) {
            if (player instanceof ServerPlayer sp) sp.sendSystemMessage(Msg.sealedBlocked(stack), true);
            return InteractionResult.FAIL;
        }
        return InteractionResult.PASS;
    }

    /**
     * Inventory/drop guard used by the packet mixin: sealed items ask to be unsealed, and the item of the running
     * challenge can't be dropped, moved or stashed until it's answered (no escaping the vanish by throwing it).
     */
    public static boolean blockMove(ServerPlayer p, ItemStack stack, boolean sealOnly) {
        if (stack == null || stack.isEmpty() || p.isCreative()) return false;
        if (ItemUtil.isLocked(stack)) {
            requestUnseal(p, stack);
            return true;
        }
        if (sealOnly || !WorldToggle.enabled()) return false;
        PlayerSession s = SESSIONS.get(p.getUUID());
        Challenge a = s == null ? null : s.queue.active();
        if (a != null && a.kind.itemBound && a.itemId != null && a.itemId.equals(ItemUtil.id(stack))) {
            p.sendSystemMessage(Msg.challengeLocked(stack), true);
            return true;
        }
        return false;
    }

    /** Any item can be asked: curated lessons or ones the client generates from the game's Japanese names. */
    private static boolean teachable(String id) {
        return id != null && !id.isEmpty() && !id.equals("minecraft:air");
    }

    public static void requestUnseal(ServerPlayer player, ItemStack stack) {
        PlayerSession session = SESSIONS.get(player.getUUID());
        if (session != null && participates(player))
            checkHeld(session, stack, ItemUtil.id(stack), -1, System.currentTimeMillis());
    }

    private static void scanMobs(ServerPlayer p, PlayerSession s, long now) {
        KotobaConfig cfg = s.settings;
        if (!cfg.mobShoutEnabled || now - s.lastShoutMs < cfg.mobShoutCooldownSec * 1000L) return;
        List<Mob> mobs = p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(10),
                m -> m.isAlive() && m.getTarget() == p && SHOUT_MOBS.contains(BuiltInRegistries.ENTITY_TYPE.getKey(m.getType()).toString()));
        if (mobs.isEmpty()) return;
        Mob nearest = mobs.stream().min(Comparator.comparingDouble(m -> m.distanceToSqr(p))).orElseThrow();
        String type = BuiltInRegistries.ENTITY_TYPE.getKey(nearest.getType()).toString();
        String target = KotobaCraft.lexicon().contains(type) ? type : SHOUT_GENERIC_ID;
        if (!KotobaCraft.lexicon().contains(target)) return;
        s.lastShoutMs = now;
        offer(s, ChallengeKind.SHOUT, target, null, 0, -1, true);
    }

    public static void maybeLucky(ServerPlayer p) {
        PlayerSession s = SESSIONS.get(p.getUUID());
        if (s == null || !participates(p) || !s.settings.luckyChallengeEnabled || !KotobaCraft.lexicon().contains(LUCKY_ID)) return;
        long now = System.currentTimeMillis();
        if (now - s.lastLuckyMs < 60_000L || p.getRandom().nextDouble() >= s.settings.luckyChance) return;
        s.lastLuckyMs = now;
        offer(s, ChallengeKind.LUCKY, LUCKY_ID, null, 0, -1, false);
    }

    private static void maybeHaggle(ServerPlayer p) {
        PlayerSession s = SESSIONS.get(p.getUUID());
        if (s == null || !participates(p) || !s.settings.villagerHaggleEnabled || !KotobaCraft.lexicon().contains(HAGGLE_ID)) return;
        long now = System.currentTimeMillis();
        if (now - s.lastHaggleMs < s.settings.villagerHaggleCooldownSec * 1000L) return;
        s.lastHaggleMs = now;
        offer(s, ChallengeKind.HAGGLE, HAGGLE_ID, null, 0, -1, false);
    }

    private static void offer(PlayerSession s, ChallengeKind kind, String target, String itemId, int count, int slot, boolean urgent) {
        s.queue.offer(new Challenge(IDS.incrementAndGet(), kind, target, itemId, count, slot, System.currentTimeMillis()), urgent);
    }

    private static void startNext(ServerPlayer p, PlayerSession s, long now) {
        while (true) {
            int limitSec = s.settings.timeLimitSec;
            Challenge c = s.queue.startNext(now, 0);
            if (c == null) return;
            if (c.kind == ChallengeKind.SHOUT) limitSec = Math.min(limitSec, SHOUT_TIME_LIMIT_SEC);
            c.deadlineMs = now + limitSec * 1000L;
            // Item challenges only make sense while the item is still in the inventory.
            if (c.kind.itemBound && ItemUtil.countAll(p.getInventory()).getOrDefault(c.itemId, 0) <= 0) {
                s.queue.complete(c.id);
                continue;
            }
            ServerPlayNetworking.send(p, new ChallengeStart(c.id, c.kind.name(), c.targetId, c.itemId == null ? "" : c.itemId,
                    c.count, limitSec * 1000, s.state.level(c.targetId)));
            return;
        }
    }

    // ------------------------------------------------------------------ resolution

    private static void onResult(ServerPlayer p, ChallengeResult payload) {
        PlayerSession s = SESSIONS.get(p.getUUID());
        if (s == null) return;
        Challenge active = s.queue.active();
        if (active == null || active.id != payload.id()) return;
        Tier tier;
        try {
            tier = Tier.valueOf(payload.tier());
        } catch (IllegalArgumentException e) {
            tier = Tier.FAIL;
        }
        resolve(p, s, active, tier, payload.phrase(), payload.shown());
    }

    /** Server-side guess of whether the client asked for the sentence (used when no result arrives, i.e. timeout). */
    private static boolean likelyPhrase(PlayerSession s, Challenge c) {
        LexiconEntry e = KotobaCraft.lexicon().get(c.targetId);
        if (e == null || !e.hasJa() || e.ja.phraseChoices().isEmpty()) return false;
        if (c.kind == ChallengeKind.SHOUT || c.kind == ChallengeKind.LUCKY || c.kind == ChallengeKind.HAGGLE
                || "event".equals(e.category)) return true;
        var lm = s.settings.effectiveLearningMode();
        return lm == com.kotobacraft.core.config.Options.LearningMode.PHRASE
                || (lm == com.kotobacraft.core.config.Options.LearningMode.AUTO_PHRASE && s.state.level(c.targetId) >= s.settings.autoPhraseMinLevel);
    }

    private static void resolve(ServerPlayer p, PlayerSession s, Challenge c, Tier tier, boolean phrase, String shown) {
        s.queue.complete(c.id);
        if (c.kind == ChallengeKind.COMPANION && tier.failed()) { companionMiss(p, s, c, tier); return; } // companion talk (N2)
        long now = System.currentTimeMillis();
        KotobaConfig cfg = s.settings;
        LexiconEntry entry = KotobaCraft.lexicon().get(c.targetId);
        String category = entry != null ? entry.category : "item";
        boolean tracksMastery = c.kind.itemBound || c.kind == ChallengeKind.SHOUT
                || com.kotobacraft.core.lexicon.WordCards.isCard(c.targetId);
        if (tier != Tier.SKIPPED) VerbReview.noteShown(s.state, entry, phrase, shown, now);
        // Event challenges (lucky/haggle/shout) never cost items; a failed sealed item simply stays sealed.
        ResultOutcome o = s.state.apply(c.targetId, tier, now, cfg.cooldownScale, cfg.consecutiveFailsForDebuff, tracksMastery, phrase);
        if (o.oldLevel() < SrsMath.MAX_LEVEL && o.newLevel() == SrsMath.MAX_LEVEL) {
            if (c.kind.itemBound) {
                Component mastered = Msg.mastered(entry);
                if (mastered != null) p.sendSystemMessage(mastered);
                p.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.PLAYER_LEVELUP),
                        SoundSource.PLAYERS, p.getX(), p.getY(), p.getZ(), 1.0f, 1.0f, p.getRandom().nextLong()));
            }
            long count = s.state.mastery.values().stream().filter(r -> r.level == SrsMath.MAX_LEVEL).count();
            if (count % 10 == 0) {
                p.level().getServer().getPlayerList().broadcastSystemMessage(Msg.masteryMilestone(p.getName().getString(), count), false);
            }
        }

        boolean itemLost = false;
        String message;
        String itemName = c.itemId != null ? itemName(c.itemId) : "";
        if (tier == Tier.SKIPPED) {
            message = Msg.skipped();
        } else if (tier.passed()) {
            if (c.kind == ChallengeKind.SEALED) unsealAll(p, c.itemId);
            if (tier == Tier.PERFECT) {
                GameEffects.perfect(p);
                if (c.kind.itemBound) GameEffects.apply(p, RewardPlanner.perfectBuffs(category, o.feverLevel()));
            } else {
                GameEffects.good(p);
            }
            switch (c.kind) {
                case SHOUT -> GameEffects.shockwave(p, 6.0);
                case LUCKY -> luckyReward(p);
                case HAGGLE -> GameEffects.apply(p, new BuffSpec("hero_of_the_village", 20 * 120, 0));
                default -> { }
            }
            if (o.feverTriggered() > 0) GameEffects.fever(p);
            if (phrase) GameEffects.apply(p, new BuffSpec("xp", 0, tier == Tier.PERFECT ? 8 : 4));
            message = Msg.passed(tier, o, c.kind, phrase);
        } else if (o.shieldUsed()) {
            GameEffects.shieldBlock(p);
            message = Msg.shield();
        } else {
            if (c.kind == ChallengeKind.SHOUT) GameEffects.enrage(p, 10);
            if (p.isCreative() && c.kind.itemBound) {
                message = (tier == Tier.TIMEOUT ? "時間切れ… " : "残念… ") + "크리에이티브 모드라 아이템은 그대로예요";
            } else if (c.kind.itemBound && c.kind != ChallengeKind.SEALED && o.loseItem()) {
                int[] r = loseItems(p, c, cfg.enchantedProtectMode);
                itemLost = r[0] > 0;
                if (r[0] > 0) GameEffects.vanish(p);
                if (r[1] > 0) GameEffects.seal(p);
                message = Msg.lost(tier, itemName, r[0], r[1]);
            } else if (phrase && c.kind.itemBound && c.kind != ChallengeKind.SEALED) {
                message = Msg.phraseMiss(tier);
            } else {
                message = Msg.failedEvent(tier, c.kind);
            }
            if (o.applyDebuff() && !p.isCreative()) GameEffects.apply(p, RewardPlanner.failDebuff(s.state.consecutiveFails));
        }
        if (tier == Tier.FAIL || tier == Tier.TIMEOUT) {
            Component answer = Msg.answer(entry, phrase, shown);
            if (answer != null) p.sendSystemMessage(answer);
        }
        s.lastCounts = ItemUtil.countAll(p.getInventory());
        ServerPlayNetworking.send(p, new ChallengeEnd(c.id, tier.name(), o.combo(), o.kotobaXpGained(), o.feverLevel(),
                s.state.shieldCharges, itemLost, o.shieldUsed(), message));
        sync(p, s);
        if (tier.passed() && o.kotobaXpGained() > 0) p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(Component.literal("[言霊] +" + o.kotobaXpGained() + " 포인트 · 잔액 " + s.state.points() + " (O키: 상점)").withStyle(net.minecraft.ChatFormatting.GOLD)));
        save(s);
    }

    /** @return {removed, sealed} */
    private static int[] loseItems(ServerPlayer p, Challenge c, ProtectMode mode) {
        Inventory inv = p.getInventory();
        Set<Integer> order = new LinkedHashSet<>();
        if (c.slot >= 0) order.add(c.slot);
        order.add(inv.getSelectedSlot());
        for (int i = 0; i < inv.getContainerSize(); i++) order.add(i);
        int remaining = Math.max(1, c.count);
        int removed = 0;
        int sealed = 0;
        for (int slot : order) {
            if (remaining <= 0) break;
            if (slot < 0 || slot >= inv.getContainerSize()) continue;
            ItemStack st = inv.getItem(slot);
            if (st.isEmpty() || !c.itemId.equals(ItemUtil.id(st)) || ItemUtil.isSealed(st)) continue;
            if (mode == ProtectMode.SEAL && ItemUtil.isValuable(st)) {
                ItemUtil.setSealed(st, true);
                sealed += st.getCount();
                remaining -= st.getCount();
            } else {
                int take = Math.min(remaining, st.getCount());
                st.shrink(take);
                removed += take;
                remaining -= take;
            }
        }
        inv.setChanged();
        return new int[]{removed, sealed};
    }

    private static void unsealAll(ServerPlayer p, String itemId) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && itemId.equals(ItemUtil.id(st)) && ItemUtil.isSealed(st)) ItemUtil.setSealed(st, false);
        }
        inv.setChanged();
    }

    /** 言霊の宝: repair the held tool a bit, otherwise emeralds; always some XP. */
    private static void luckyReward(ServerPlayer p) {
        ItemStack held = p.getMainHandItem();
        if (held.isDamageableItem() && held.getDamageValue() > 0) {
            held.setDamageValue(Math.max(0, held.getDamageValue() - Math.max(1, held.getMaxDamage() / 7)));
        } else {
            ItemStack emeralds = new ItemStack(Items.EMERALD, 1 + p.getRandom().nextInt(2));
            if (!p.getInventory().add(emeralds)) p.spawnAtLocation(p.level(), emeralds);
        }
        GameEffects.apply(p, new BuffSpec("xp", 0, 10));
    }

    private static String itemName(String itemId) {
        try {
            return new ItemStack(BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(itemId))).getHoverName().getString();
        } catch (Exception e) {
            return itemId;
        }
    }

    // ------------------------------------------------------------------ companion talk (N2)

    /** True when the player takes part and has no active or queued challenge (the companion may start a talk). */
    public static boolean companionReady(ServerPlayer p) {
        PlayerSession s = SESSIONS.get(p.getUUID());
        return s != null && participates(p) && p.isAlive() && s.queue.active() == null && s.queue.waitingCount() == 0;
    }

    /** Starts a companion reply challenge for lexicon id {@code kotoba:companion/...}; false when busy. */
    public static boolean startCompanionChallenge(ServerPlayer p, String id) {
        if (!companionReady(p) || !KotobaCraft.lexicon().contains(id)) return false;
        PlayerSession s = SESSIONS.get(p.getUUID());
        offer(s, ChallengeKind.COMPANION, id, null, 0, -1, false);
        startNext(p, s, System.currentTimeMillis());
        return true;
    }

    /** A missed companion reply never punishes: no combo/fever/debuff change; the companion shows the model answer. */
    private static void companionMiss(ServerPlayer p, PlayerSession s, Challenge c, Tier tier) {
        String message = com.kotobacraft.server.companion.CompanionTalk.onMiss(p, c.targetId);
        ServerPlayNetworking.send(p, new ChallengeEnd(c.id, tier.name(), s.state.combo, 0,
                s.state.activeFeverLevel(System.currentTimeMillis()), s.state.shieldCharges, false, false, message));
    }
}
