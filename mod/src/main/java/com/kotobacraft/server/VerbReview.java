package com.kotobacraft.server;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.WordCards;
import com.kotobacraft.core.srs.MasteryRecord;
import com.kotobacraft.core.srs.PlayerKotobaState;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Verb/adjective card review: once a card's verb has been shown in a sentence it gets a mastery record; when the
 * player has been idle (no challenge) for a while and a card is due, one card is reviewed as a non-item challenge.
 */
final class VerbReview {
    static final long IDLE_MS = 90_000L;
    static final long COOLDOWN_MS = 180_000L;
    /** A freshly met verb waits this long before its first review. */
    static final long FIRST_REVIEW_DELAY_MS = 300_000L;

    private long lastBusyMs = System.currentTimeMillis();
    private long lastReviewMs;

    private VerbReview() {}

    /**
     * @param busy  true while the player has an active or queued challenge
     * @param start starts a challenge for the card id; returns whether it started
     */
    static void register(Predicate<ServerPlayer> participates, Function<ServerPlayer, PlayerKotobaState> state,
                         Predicate<ServerPlayer> busy, BiPredicate<ServerPlayer, String> start) {
        Map<UUID, VerbReview> sessions = new HashMap<>();
        ServerPlayConnectionEvents.JOIN.register((h, s, server) -> sessions.put(h.getPlayer().getUUID(), new VerbReview()));
        ServerPlayConnectionEvents.DISCONNECT.register((h, server) -> sessions.remove(h.getPlayer().getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 != 0) return;
            long now = System.currentTimeMillis();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                VerbReview v = sessions.get(p.getUUID());
                if (v == null) continue;
                PlayerKotobaState st = state.apply(p);
                if (st == null || !participates.test(p) || !p.isAlive() || busy.test(p)) {
                    v.lastBusyMs = now;
                    continue;
                }
                if (now - v.lastBusyMs < IDLE_MS || now - v.lastReviewMs < COOLDOWN_MS) continue;
                String due = mostOverdue(st, now);
                if (due != null && start.test(p, due)) {
                    v.lastReviewMs = now;
                    v.lastBusyMs = now;
                }
            }
        });
    }

    /** Records the verbs/adjectives the player just met (sentence shown or passed) as cards; no new save fields. */
    static void noteShown(PlayerKotobaState st, LexiconEntry entry, boolean phrase, String shown, long now) {
        if (st == null) return;
        for (String id : WordCards.cardIdsShown(entry, phrase, shown)) {
            if (st.peek(id) != null || !KotobaCraft.lexicon().contains(id)) continue;
            MasteryRecord r = st.record(id);
            r.dueAtMs = now + FIRST_REVIEW_DELAY_MS;
        }
    }

    private static String mostOverdue(PlayerKotobaState st, long now) {
        String best = null;
        long bestDue = Long.MAX_VALUE;
        for (Entry<String, MasteryRecord> e : st.mastery.entrySet()) {
            MasteryRecord r = e.getValue();
            if (!WordCards.isCard(e.getKey()) || !r.isDue(now) || r.dueAtMs >= bestDue) continue;
            if (!KotobaCraft.lexicon().contains(e.getKey())) continue;
            best = e.getKey();
            bestDue = r.dueAtMs;
        }
        return best;
    }
}
