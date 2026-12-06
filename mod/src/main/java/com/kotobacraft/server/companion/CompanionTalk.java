package com.kotobacraft.server.companion;

import com.kotobacraft.network.KotobaPayloads.CompanionSay;
import com.kotobacraft.server.KotobaServer;
import com.kotobacraft.server.companion.CompanionDialogues.Dialogue;
import com.kotobacraft.server.companion.CompanionDialogues.Line;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Contract between the companion entity (worker N1) and the dialogue system (worker N2).
 * N2 owns and fills in this class; N1 only calls these methods.
 * <p>
 * Flow: the companion says a line ({@link CompanionSay} → speech bubble + TTS on the client), then — once the line has
 * had time to be heard — a {@code COMPANION} voice challenge starts whose accepted answers are the dialogue's replies.
 * Pass: normal XP/points and the client shows the companion's reaction. Miss: no penalty; the companion gently shows
 * the model answer (see {@link #onMiss}).
 */
public final class CompanionTalk {
    /** Moments and idle chatter: at most one companion line per 2 minutes. */
    static final long LINE_COOLDOWN_MS = 120_000L;
    /** The same dialogue at most once per 20 minutes. */
    static final long SAME_LINE_MS = 1_200_000L;
    /** Idle chatter roughly every 5 minutes... */
    static final long IDLE_EVERY_MS = 300_000L;
    /** ...but only after the player has had no challenge for this long. */
    static final long IDLE_QUIET_MS = 60_000L;
    /** Double-click guard for right-click talks. */
    static final long INTERACT_GUARD_MS = 2_500L;

    private static final Random RANDOM = new Random();
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    private static final class Session {
        final Map<String, Long> said = new HashMap<>();
        long lastLineMs;
        long lastBusyMs = System.currentTimeMillis();
        long lastIdleMs = System.currentTimeMillis();
        /** Lexicon id whose challenge starts at {@link #pendingAtMs} (after the companion's line was spoken). */
        String pendingId;
        long pendingAtMs;
    }

    private CompanionTalk() {}

    private static Session session(ServerPlayer p) {
        return SESSIONS.computeIfAbsent(p.getUUID(), u -> new Session());
    }

    /** Player right-clicked their companion: start a short conversation practice. */
    public static void onInteract(ServerPlayer player, Entity companion) {
        Session s = session(player);
        long now = System.currentTimeMillis();
        if (s.pendingId != null || now - s.lastLineMs < INTERACT_GUARD_MS) return;
        if (!KotobaServer.companionReady(player)) {
            player.sendSystemMessage(Component.literal("[言霊] 지금 도전 중이에요 — 끝나면 다시 말 걸어 주세요.")
                    .withStyle(ChatFormatting.GRAY), true);
            return;
        }
        Dialogue d = pick(s, CompanionDialogues.byTrigger("talk"), now, true);
        if (d != null) say(player, companion, s, d, now);
    }

    /** Called every ~20 ticks by the companion while following its owner (for idle chatter / context comments). */
    public static void tick(ServerPlayer owner, Entity companion) {
        Session s = session(owner);
        long now = System.currentTimeMillis();
        if (s.pendingId != null && now >= s.pendingAtMs) {
            String id = s.pendingId;
            s.pendingId = null;
            KotobaServer.startCompanionChallenge(owner, id);
            s.lastBusyMs = now;
            return;
        }
        if (s.pendingId != null) return;
        if (!KotobaServer.companionReady(owner)) {
            s.lastBusyMs = now;
            return;
        }
        if (now - s.lastBusyMs < IDLE_QUIET_MS || now - s.lastLineMs < IDLE_EVERY_MS || now - s.lastIdleMs < IDLE_EVERY_MS) return;
        s.lastIdleMs = now;
        Dialogue d = pick(s, CompanionDialogues.byTrigger("idle"), now, false);
        if (d != null) say(owner, companion, s, d, now);
    }

    /** A gameplay moment the companion may comment on (keys like "night", "diamond", "build_tall", "place_block"). */
    public static void onMoment(ServerPlayer owner, Entity companion, String momentKey) {
        if (momentKey == null) return;
        Session s = session(owner);
        long now = System.currentTimeMillis();
        if (s.pendingId != null || now - s.lastLineMs < LINE_COOLDOWN_MS || !KotobaServer.companionReady(owner)) return;
        Dialogue d = pick(s, CompanionDialogues.byTrigger(momentKey), now, false);
        if (d != null) say(owner, companion, s, d, now);
    }

    /**
     * Called by KotobaServer when a companion reply was missed or timed out: no penalty, the companion's model answer
     * goes to chat (the bubble shows it client-side). Returns the challenge-card message.
     */
    public static String onMiss(ServerPlayer p, String lexiconId) {
        Dialogue d = CompanionDialogues.byLexiconId(lexiconId);
        if (d == null) return "괜찮아요! 다음에 또 해 봐요";
        Line t = d.target();
        p.sendSystemMessage(Component.literal("[言霊] 「" + t.kanji + "」って言えばいいよ — " + t.ko
                + (d.replies.size() > 1 ? "  (다른 답: " + others(d) + ")" : "")).withStyle(ChatFormatting.AQUA));
        return "괜찮아요! 「" + t.kanji + "」라고 말하면 돼요 (벌칙 없음)";
    }

    private static String others(Dialogue d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < d.replies.size(); i++) {
            if (i > 1) sb.append(" / ");
            sb.append('「').append(d.replies.get(i).kanji).append('」');
        }
        return sb.toString();
    }

    /**
     * A dialogue not said in the last 20 minutes (random), or — when {@code fallbackOldest} — the least recently said
     * one if all were used recently; null when nothing fits.
     */
    static Dialogue pick(Session s, List<Dialogue> options, long now, boolean fallbackOldest) {
        return pick(s.said, options, now, fallbackOldest, RANDOM);
    }

    static Dialogue pick(Map<String, Long> said, List<Dialogue> options, long now, boolean fallbackOldest, Random random) {
        List<Dialogue> fresh = new ArrayList<>();
        Dialogue oldest = null;
        long oldestAt = Long.MAX_VALUE;
        for (Dialogue d : options) {
            Long at = said.get(d.id);
            if (at == null || now - at >= SAME_LINE_MS) fresh.add(d);
            else if (at < oldestAt) {
                oldest = d;
                oldestAt = at;
            }
        }
        if (!fresh.isEmpty()) return fresh.get(random.nextInt(fresh.size()));
        return fallbackOldest ? oldest : null;
    }

    /** How long to let the companion's line play before the reply challenge starts (TTS length estimate). */
    static long speakDelayMs(String kana) {
        int n = kana == null ? 0 : kana.length();
        return Math.clamp(900L + 140L * n, 1_500L, 4_500L);
    }

    private static void say(ServerPlayer p, Entity companion, Session s, Dialogue d, long now) {
        if (!ServerPlayNetworking.canSend(p, CompanionSay.TYPE)) return;
        Line npc = d.npc;
        ServerPlayNetworking.send(p, new CompanionSay(companion.getId(), npc.kanji, npc.kana == null ? "" : npc.kana,
                npc.ko == null ? "" : npc.ko, CompanionDialogues.glossJson(npc)));
        s.said.put(d.id, now);
        s.lastLineMs = now;
        s.pendingId = d.lexiconId();
        s.pendingAtMs = now + speakDelayMs(npc.kana);
    }
}
