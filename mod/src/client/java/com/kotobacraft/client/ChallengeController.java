package com.kotobacraft.client;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.client.voice.SpeechService;
import com.kotobacraft.client.voice.VoiceAttempt;
import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.PromptBuilder;
import com.kotobacraft.core.srs.Tier;
import com.kotobacraft.network.KotobaPayloads;
import com.kotobacraft.speech.EvaluateResponse;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

import java.util.Random;

/** Client-side state machine of the active challenge (HUD reads from here). */
public final class ChallengeController {
    /** Time the result card stays on screen. */
    public static final long RESULT_SHOW_MS = 3500;
    /** Extra client wait for a pending evaluation after the time limit. */
    public static final long EVAL_GRACE_MS = 4500;

    public static final class Active {
        public final long id;
        public final ChallengeKind kind;
        public final ChallengePrompt prompt;
        public final LexiconEntry entry;
        public final ItemStack icon;
        public final int count;
        public final int level;
        public long startMs;
        public long deadlineMs;
        public int attemptsLeft;
        public VoiceAttempt attempt;
        public EvaluateResponse lastEval;
        public boolean submitted;
        public KotobaPayloads.ChallengeEnd end;
        public long endShownAtMs;
        /** The player asked for a hint (hear the native reading): show the hidden reading again. */
        public boolean revealed;

        /** Lv.2+: the hiragana reading is hidden; Lv.4+: the word itself is hidden (recall from the icon + meaning). */
        public boolean hideReading() {
            return level >= 2 && !revealed && end == null;
        }

        public boolean hideWord() {
            return level >= 4 && !revealed && end == null;
        }

        Active(long id, ChallengeKind kind, ChallengePrompt prompt, LexiconEntry entry, ItemStack icon, int count, int level, long startMs, long deadlineMs, int attempts) {
            this.id = id;
            this.kind = kind;
            this.prompt = prompt;
            this.entry = entry;
            this.icon = icon;
            this.count = count;
            this.level = level;
            this.startMs = startMs;
            this.deadlineMs = deadlineMs;
            this.attemptsLeft = attempts;
        }

        public float remainingFraction(long now) {
            long total = Math.max(1, deadlineMs - startMs);
            return Math.max(0f, Math.min(1f, (deadlineMs - now) / (float) total));
        }
    }

    private static Active current;

    private ChallengeController() {}

    public static Active current() {
        return current;
    }

    public static void onStart(KotobaPayloads.ChallengeStart p) {
        if (current != null && current.attempt != null) current.attempt.cancel();
        KotobaConfig cfg = KotobaCraft.config();
        ChallengeKind kind = ChallengeKind.fromName(p.kind());
        LexiconEntry entry = KotobaCraft.lexicon().get(p.targetId());
        if (entry == null) {
            send(p.id(), Tier.SKIPPED, null, null);
            return;
        }
        double roll = new Random(p.id() * 31 + p.targetId().hashCode()).nextDouble();
        ChallengePrompt prompt = PromptBuilder.build(entry, kind, p.level(), cfg, roll);
        long now = System.currentTimeMillis();
        ItemStack icon = Icons.forEntry(entry, p.itemId());
        current = new Active(p.id(), kind, prompt, entry, icon, p.count(), p.level(), now, now + p.timeLimitMs(), cfg.attemptsPerChallenge);
        SpeechService.get().ensureSidecar();
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                kind == ChallengeKind.SHOUT ? SoundEvents.NOTE_BLOCK_BASEDRUM : SoundEvents.NOTE_BLOCK_BELL, 1.0f));
        if (cfg.autoPlayTts) SpeechService.get().speak(prompt.language(), prompt.ttsText());
        beginAttempt(current);
    }

    private static void beginAttempt(Active a) {
        a.attempt = new VoiceAttempt(a.prompt, r -> onEvaluated(a, r));
        a.attempt.start();
    }

    private static void onEvaluated(Active a, EvaluateResponse r) {
        if (a != current || a.submitted) return;
        a.lastEval = r;
        long now = System.currentTimeMillis();
        KotobaCraft.LOGGER.info("[KotobaCraft] eval target={} heard='{}' kana='{}' pron={} pitch={} tier={} passed={}",
                a.prompt.ttsText(), r.recognizedRaw, r.recognizedKana, String.format("%.2f", r.pronunciationScore),
                String.format("%.2f", r.pitchScore), r.tier, r.passed);
        boolean heardNothing = !r.passed && !r.offlineMock
                && (r.recognizedRaw == null || r.recognizedRaw.isBlank()) && (r.recognizedKana == null || r.recognizedKana.isBlank());
        if ((heardNothing || (r.softFail && !r.passed)) && now < a.deadlineMs - 1500) {
            SpeechService.get().setNotice("말소리를 못 알아들었어요 — 다시 말해 보세요");
            beginAttempt(a);
            return;
        }
        if (r.retry) {
            if (now < a.deadlineMs) beginAttempt(a);
            return;
        }
        Tier tier = Tier.fromWire(r.tier, r.passed);
        if (tier.failed() && a.attemptsLeft > 1 && now < a.deadlineMs - 1000) {
            a.attemptsLeft--;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS, 0.8f));
            beginAttempt(a);
            return;
        }
        send(a.id, tier, r, a.prompt);
        a.submitted = true;
    }

    private static void send(long id, Tier tier, EvaluateResponse r, ChallengePrompt prompt) {
        if (!ClientPlayNetworking.canSend(KotobaPayloads.ChallengeResult.TYPE)) return;
        ClientPlayNetworking.send(new KotobaPayloads.ChallengeResult(id, tier.name(),
                r == null ? 0f : (float) r.totalScore,
                r == null ? 0f : (float) r.pronunciationScore,
                r == null ? 0f : (float) r.pitchScore, prompt != null && prompt.isPhrase(),
                prompt == null ? "" : prompt.answerText()));
    }

    public static void onEnd(KotobaPayloads.ChallengeEnd p) {
        Active a = current;
        if (a == null || a.id != p.id()) return;
        a.end = p;
        a.submitted = true;
        a.endShownAtMs = System.currentTimeMillis();
        if (a.attempt != null) a.attempt.cancel();
        Tier t = Tier.valueOf(p.tier());
        var sound = switch (t) {
            case PERFECT -> SoundEvents.NOTE_BLOCK_CHIME;
            case GOOD -> SoundEvents.NOTE_BLOCK_PLING;
            case SKIPPED -> SoundEvents.NOTE_BLOCK_HAT;
            default -> SoundEvents.NOTE_BLOCK_DIDGERIDOO;
        };
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0f));
    }

    /** Client tick: PTT handling + client-side timeout. */
    private static long lastTickMs;

    public static void tick(boolean pttDown, boolean pttWasDown) {
        Active a = current;
        long now = System.currentTimeMillis();
        long dt = lastTickMs == 0 ? 0 : now - lastTickMs;
        lastTickMs = now;
        if (a == null) return;
        // Singleplayer pause (menu / book screen): freeze the countdown.
        if (Minecraft.getInstance().isPaused() && a.end == null && dt > 0 && dt < 5_000) {
            a.startMs += dt;
            a.deadlineMs += dt;
            return;
        }
        if (a.end != null) {
            if (now - a.endShownAtMs > RESULT_SHOW_MS) current = null;
            return;
        }
        if (a.attempt != null && !a.submitted) {
            if (pttDown && !pttWasDown) a.attempt.pttPress();
            if (!pttDown && pttWasDown) a.attempt.pttRelease();
        }
        boolean evaluating = a.attempt != null && a.attempt.phase() == VoiceAttempt.Phase.EVALUATING;
        if (!a.submitted && now > a.deadlineMs && (!evaluating || now > a.deadlineMs + EVAL_GRACE_MS)) {
            if (a.attempt != null) a.attempt.cancel();
            send(a.id, Tier.TIMEOUT, a.lastEval, a.prompt);
            a.submitted = true;
        }
        // Safety: the server never answered (e.g. disconnected) – drop the card.
        if (a.submitted && a.end == null && now > a.deadlineMs + 15_000) current = null;
    }

    public static void hearNative() {
        Active a = current;
        if (a != null) {
            a.revealed = true;
            SpeechService.get().speak(a.prompt.language(), a.prompt.ttsText());
        }
    }

    public static void reset() {
        if (current != null && current.attempt != null) current.attempt.cancel();
        current = null;
    }
}
