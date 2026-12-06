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
        if (last == null) return;
        // Wait for respawn so the death screen does not consume the speaking time.
        if (now.deaths > last.deaths) {
            start.test("shimatta");
            return;
        }
        if (now.damage > last.damage) start.test("itai");
        if (now.sleeping && !last.sleeping) start.test("oyasuminasai");
        if (last.level == now.level && now.level.dimension().equals(Level.OVERWORLD)) {
            if ((last.night || last.sleeping) && !now.night && !now.sleeping) start.test("ohayou");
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
}
