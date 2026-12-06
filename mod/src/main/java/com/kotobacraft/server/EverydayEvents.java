package com.kotobacraft.server;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.MobCategory;
import java.util.List;
import net.minecraft.world.level.Level;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Observes gameplay transitions without consuming or modifying the underlying actions. */
final class EverydayEvents {
    private static final Map<EntityType<?>, String> ANIMALS = Map.of(
            EntityTypes.WOLF, "inu", EntityTypes.CAT, "neko", EntityTypes.COW, "ushi",
            EntityTypes.PIG, "buta", EntityTypes.CHICKEN, "niwatori", EntityTypes.SHEEP, "hitsuji");

    private final Set<EntityType<?>> seen = new HashSet<>();
    private final Actions actions = new Actions();
    private Snapshot previous;
    private boolean joining = true;

    static void register(Predicate<ServerPlayer> participates, BiPredicate<ServerPlayer, String> start) {
        Map<UUID, EverydayEvents> sessions = new HashMap<>();
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                sessions.put(handler.getPlayer().getUUID(), new EverydayEvents()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> sessions.remove(handler.getPlayer().getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 4 != 0) return;
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                EverydayEvents session = sessions.get(p.getUUID());
                if (session == null) continue;
                if (participates.test(p)) {
                    if (p.isAlive()) session.scan(p, phrase -> start.test(p, "kotoba:phrase/" + phrase),
                            server.getTickCount() % 20 == 0);
                } else {
                    session.previous = null;
                }
                session.joining = false;
            }
        });
    }

    private record Snapshot(Level level, boolean night, boolean rain, boolean sleeping, int deaths,
                            int damage, int trades, int xpLevel, Item food, int foodUsed) {
        static Snapshot read(ServerPlayer p) {
            Level level = p.level();
            long time = Math.floorMod(level.getOverworldClockTime(), 24_000L);
            var used = p.getUseItem();
            Item food = used.has(DataComponents.FOOD) ? used.getItem() : null;
            var stats = p.getStats();
            return new Snapshot(level, time >= 13_000 && time < 23_000, level.isRaining(), p.isSleeping(),
                    stats.getValue(Stats.CUSTOM, Stats.DEATHS), stats.getValue(Stats.CUSTOM, Stats.DAMAGE_TAKEN),
                    stats.getValue(Stats.CUSTOM, Stats.TRADED_WITH_VILLAGER), p.experienceLevel, food,
                    food == null ? 0 : stats.getValue(Stats.ITEM_USED, food));
        }
    }

    private void scan(ServerPlayer p, Predicate<String> start, boolean checkAnimals) {
        Snapshot last = previous;
        Snapshot now = Snapshot.read(p);
        previous = now;
        if (joining) start.test("tadaima");
        if (last == null) {
            actions.reset(p);
            return;
        }
        // Wait for respawn so the death screen does not consume the speaking time.
        if (now.deaths > last.deaths) {
            String killer = actions.killer(p);
            if (killer == null || !start.test(killer)) start.test("shimatta");
            return;
        }
        if (actions.check(p, last, now, start)) return;
        if (now.damage > last.damage) start.test("itai");
        if (now.sleeping && !last.sleeping) start.test("oyasuminasai");
        if (last.level == now.level && now.level.dimension().equals(Level.OVERWORLD)) {
            if ((last.night || last.sleeping) && !now.night && !now.sleeping
                    && !(last.night && !last.sleeping && start.test("asa_da"))) start.test("ohayou");
            if (now.night && !last.night) start.test("yoru");
            if (now.rain && !last.rain && now.level.isRainingAt(p.blockPosition())) start.test("ame");
        }
        if (now.trades > last.trades && !start.test("kore_wo_kudasai")) start.test("ikura_desu_ka");
        if (now.food != null && now.food != last.food) start.test("itadakimasu");
        if (last.food != null && p.getStats().getValue(Stats.ITEM_USED, last.food) > last.foodUsed) start.test("oishii");
        if (now.xpLevel > last.xpLevel) start.test("yatta");
        if (checkAnimals && seen.size() < ANIMALS.size()) {
            p.level().getEntitiesOfClass(Animal.class, p.getBoundingBox().inflate(8),
                    a -> ANIMALS.containsKey(a.getType()) && !seen.contains(a.getType()) && a.isAlive()
                            && (!(a instanceof Wolf wolf) || wolf.isTame()) && p.hasLineOfSight(a))
                    .stream().sorted(Comparator.comparingDouble(p::distanceToSqr))
                    .map(Animal::getType).distinct().filter(type -> start.test(ANIMALS.get(type)))
                    .findFirst().ifPresent(seen::add);
        }
    }

    /** Action phrases (lexicon_actions.json): kills, being defeated, hunger, danger, dimensions, crafting, fishing, rides. */
    private static final class Actions {
        private static final Map<EntityType<?>, String> MOBS = Map.ofEntries(
                Map.entry(EntityTypes.ZOMBIE, "zombie"), Map.entry(EntityTypes.SKELETON, "skeleton"),
                Map.entry(EntityTypes.CREEPER, "creeper"), Map.entry(EntityTypes.SPIDER, "kumo"),
                Map.entry(EntityTypes.ENDERMAN, "enderman"), Map.entry(EntityTypes.SLIME, "slime"),
                Map.entry(EntityTypes.WITCH, "witch"), Map.entry(EntityTypes.BLAZE, "blaze"),
                Map.entry(EntityTypes.PIGLIN, "piglin"), Map.entry(EntityTypes.DROWNED, "drowned"),
                Map.entry(EntityTypes.PHANTOM, "phantom"), Map.entry(EntityTypes.ENDER_DRAGON, "dragon"));
        private static final Set<EntityType<?>> NAMED_KILLERS = Set.of(EntityTypes.ZOMBIE, EntityTypes.SKELETON, EntityTypes.CREEPER);
        private static final long MOB_KILL_COOLDOWN_MS = 180_000L;
        private static List<Item> tools;

        private final Map<EntityType<?>, Integer> kills = new HashMap<>();
        private final Map<EntityType<?>, Integer> killedBy = new HashMap<>();
        private final Map<EntityType<?>, Long> lastKillPhrase = new HashMap<>();
        private int mobKills, fish, crafted, diamonds, food;
        private float health;
        private boolean holdingFood, riding, diamondFound, gohanNext;

        private static List<Item> tools() {
            if (tools == null) tools = BuiltInRegistries.ITEM.stream()
                    .filter(i -> BuiltInRegistries.ITEM.getKey(i).getPath().matches(".+_(pickaxe|axe|shovel|hoe|sword)"))
                    .toList();
            return tools;
        }

        private static boolean hostile(EntityType<?> t) {
            return t.getCategory() == MobCategory.MONSTER || MOBS.containsKey(t);
        }

        private static void count(ServerPlayer p, net.minecraft.stats.StatType<EntityType<?>> stat, Map<EntityType<?>, Integer> into,
                                  boolean hostileOnly) {
            into.clear();
            for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
                if (hostileOnly && !hostile(t)) continue;
                int v = p.getStats().getValue(stat, t);
                if (v > 0) into.put(t, v);
            }
        }

        /** Re-reads every counter so nothing that happened before (or while not participating) fires. */
        void reset(ServerPlayer p) {
            var stats = p.getStats();
            count(p, Stats.ENTITY_KILLED, kills, true);
            count(p, Stats.ENTITY_KILLED_BY, killedBy, false);
            mobKills = stats.getValue(Stats.CUSTOM, Stats.MOB_KILLS);
            fish = stats.getValue(Stats.CUSTOM, Stats.FISH_CAUGHT);
            crafted = 0;
            for (Item t : tools()) crafted += stats.getValue(Stats.ITEM_CRAFTED, t);
            diamonds = stats.getValue(Stats.ITEM_PICKED_UP, Items.DIAMOND);
            food = p.getFoodData().getFoodLevel();
            health = p.getHealth();
            holdingFood = p.getMainHandItem().has(DataComponents.FOOD);
            riding = p.getVehicle() != null;
        }

        /** After a respawn: the phrase for the mob that defeated the player, or null. */
        String killer(ServerPlayer p) {
            Map<EntityType<?>, Integer> before = new HashMap<>(killedBy);
            reset(p);
            for (var e : killedBy.entrySet()) {
                if (e.getValue() > before.getOrDefault(e.getKey(), 0)) {
                    EntityType<?> t = e.getKey();
                    if (NAMED_KILLERS.contains(t)) return MOBS.get(t) + "_ni_yarareta";
                    return hostile(t) ? "yarareta" : null;
                }
            }
            return null;
        }

        /** Updates all counters, then starts at most one action phrase; true if one started. */
        boolean check(ServerPlayer p, Snapshot last, Snapshot now, Predicate<String> start) {
            var stats = p.getStats();
            int mk = stats.getValue(Stats.CUSTOM, Stats.MOB_KILLS);
            EntityType<?> killed = null;
            if (mk > mobKills) {
                Map<EntityType<?>, Integer> before = new HashMap<>(kills);
                count(p, Stats.ENTITY_KILLED, kills, true);
                for (var e : kills.entrySet()) {
                    if (e.getValue() > before.getOrDefault(e.getKey(), 0)) {
                        killed = e.getKey();
                        if (MOBS.containsKey(killed)) break;
                    }
                }
            }
            int fishNow = stats.getValue(Stats.CUSTOM, Stats.FISH_CAUGHT);
            int craftedNow = 0;
            for (Item t : tools()) craftedNow += stats.getValue(Stats.ITEM_CRAFTED, t);
            int dia = stats.getValue(Stats.ITEM_PICKED_UP, Items.DIAMOND);
            int foodNow = p.getFoodData().getFoodLevel();
            float hp = p.getHealth();
            boolean hold = p.getMainHandItem().has(DataComponents.FOOD);
            boolean ride = p.getVehicle() != null;

            boolean killedNew = mk > mobKills, fished = fishNow > fish, craftedNew = craftedNow > crafted,
                    diamondNew = dia > diamonds, hungry = foodNow <= 6 && food > 6,
                    grabbedFood = hold && !holdingFood && foodNow <= 6, danger = hp <= 6 && health > 6,
                    mounted = ride && !riding;
            mobKills = mk; fish = fishNow; crafted = craftedNow; diamonds = dia; food = foodNow;
            health = hp; holdingFood = hold; riding = ride;

            if (danger && start.test("abunai")) return true;
            if (now.damage > last.damage) {
                var src = p.getLastDamageSource();
                if (src != null && src.is(DamageTypeTags.IS_FALL) && start.test("ochita_itata")) return true;
            }
            if (killedNew && killed != null && killPhrase(killed, start)) return true;
            if (now.level != last.level) {
                if (now.level.dimension().equals(Level.NETHER) && start.test("atsui")) return true;
                if (now.level.dimension().equals(Level.END) && start.test("kurai_kowai")) return true;
            }
            if (diamondNew && !diamondFound && start.test("daiya_wo_mitsuketa")) return diamondFound = true;
            if (craftedNew && start.test("dekita")) return true;
            if (fished && start.test("tsureta")) return true;
            if (mounted && start.test("shuppatsu_shiyou")) return true;
            if (hungry && start.test("onaka_ga_suita")) return true;
            if (grabbedFood) {
                String first = gohanNext ? "gohan_wo_tabeyou" : "nani_wo_tabeyou";
                String second = gohanNext ? "nani_wo_tabeyou" : "gohan_wo_tabeyou";
                if (start.test(first) || start.test(second)) {
                    gohanNext = !gohanNext;
                    return true;
                }
            }
            return false;
        }

        /** Per mob type at most once per 3 minutes (the shared 10-minute per-phrase rule also applies). */
        private boolean killPhrase(EntityType<?> type, Predicate<String> start) {
            long nowMs = System.currentTimeMillis();
            Long prev = lastKillPhrase.get(type);
            if (prev != null && nowMs - prev < MOB_KILL_COOLDOWN_MS) return false;
            String name = MOBS.get(type);
            boolean ok = name != null && start.test(name + "_wo_taoshita") || start.test("yattsuketa");
            if (ok) lastKillPhrase.put(type, nowMs);
            return ok;
        }
    }
}
