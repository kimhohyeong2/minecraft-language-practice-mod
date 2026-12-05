package com.kotobacraft.client.voice;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.audio.AudioRecorder;
import com.kotobacraft.audio.MockEvaluator;
import com.kotobacraft.audio.WavCodec;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Options.MicMode;
import com.kotobacraft.core.config.Options.OfflineBehavior;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.speech.EvaluateRequest;
import com.kotobacraft.speech.EvaluateResponse;
import com.kotobacraft.speech.SpeechClient;
import net.minecraft.client.Minecraft;

import java.util.Base64;
import java.util.function.Consumer;

/**
 * One "say it" attempt: capture (VAD / push-to-talk / sidecar recorder) → evaluate (sidecar, or offline mock) →
 * callback on the client thread. Used by live challenges and by the risk-free Practice Mode.
 */
public final class VoiceAttempt {
    public enum Phase { IDLE, LISTENING, RECORDING, EVALUATING, DONE }

    private final ChallengePrompt prompt;
    private final Consumer<EvaluateResponse> onResult;
    private volatile Phase phase = Phase.IDLE;
    private volatile boolean cancelled;
    private boolean sidecarRecording;
    private volatile String status = "";

    public VoiceAttempt(ChallengePrompt prompt, Consumer<EvaluateResponse> onResult) {
        this.prompt = prompt;
        this.onResult = onResult;
    }

    public Phase phase() { return phase; }
    public String status() { return status; }
    public ChallengePrompt prompt() { return prompt; }

    /** The challenge bell / retry tone must not be heard as the answer. */
    static final long CUE_MS = 700;

    private static KotobaConfig cfg() { return KotobaCraft.config(); }
    private static SpeechService svc() { return SpeechService.get(); }

    /** Begins listening according to the configured mic mode. */
    public void start() {
        cancelled = false;
        MicMode mode = cfg().micMode;
        // Push-to-talk without a bound key would leave the player stuck: listen hands-free instead.
        if (mode == MicMode.PTT && !com.kotobacraft.client.KotobaKeys.bound(com.kotobacraft.client.KotobaKeys.TALK)) mode = MicMode.VAD;
        if (mode == MicMode.SIDECAR_FALLBACK) {
            phase = Phase.LISTENING;
            autoSidecarRecord("듣는 중… 말해 보세요 (사이드카 마이크)");
            return;
        }
        AudioRecorder rec = svc().recorder();
        if (!rec.open()) {
            svc().setNotice(rec.lastError());
            phase = Phase.LISTENING;
            autoSidecarRecord("듣는 중… 말해 보세요 (사이드카 마이크)");
            return;
        }
        phase = Phase.LISTENING;
        if (mode == MicMode.VAD) {
            rec.armVad(cfg().vadThreshold, this::onCaptured);
            rec.suppressFor(CUE_MS);
            scheduleFallback();
            status = "듣는 중… 말해 보세요 (자동 감지)";
        } else {
            status = "[" + com.kotobacraft.client.KotobaKeys.label(com.kotobacraft.client.KotobaKeys.TALK) + "] 를 누른 채로 말하세요";
        }
    }

    /**
     * Hands-free recording when the Java microphone can't be used: the sidecar records a fixed window
     * (longer for sentences) and stops by itself, so no key is ever needed.
     */
    private void autoSidecarRecord(String message) {
        pttPress();
        status = message;
        long windowMs = prompt.isPhrase() ? 6000 : 3500;
        java.util.concurrent.CompletableFuture.delayedExecutor(windowMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .execute(() -> Minecraft.getInstance().execute(() -> { if (!cancelled) pttRelease(); }));
    }

    /** Every 4 s without a VAD trigger, let the speech engine judge the last 4 s itself, so listening never stalls. */
    private void scheduleFallback() {
        java.util.concurrent.CompletableFuture.delayedExecutor(FALLBACK_MS, java.util.concurrent.TimeUnit.MILLISECONDS).execute(() -> {
            if (cancelled || phase != Phase.LISTENING) return;
            AudioRecorder rec = svc().recorder();
            fallback = true;
            if (rec.isCapturing() || rec.takeRecentIfVoiced() == null) {
                fallback = false;
                scheduleFallback();
            }
        });
    }

    static final long FALLBACK_MS = 4000;
    private volatile boolean fallback;

    private boolean useSidecarRecorder() {
        return cfg().micMode == MicMode.SIDECAR_FALLBACK || !svc().recorder().isOpen();
    }

    public void pttPress() {
        if (phase != Phase.LISTENING) return;
        phase = Phase.RECORDING;
        status = "녹음 중… (키를 떼면 평가)";
        if (useSidecarRecorder()) {
            sidecarRecording = true;
            svc().client().recordStart().exceptionally(t -> {
                fail("사이드카 녹음 실패: " + SpeechClient.describe(t));
                return null;
            });
        } else {
            svc().recorder().beginManual(this::onCaptured);
        }
    }

    public void pttRelease() {
        if (phase != Phase.RECORDING) return;
        if (sidecarRecording) {
            sidecarRecording = false;
            phase = Phase.EVALUATING;
            status = "평가 중…";
            svc().client().recordStop().thenAccept(r -> {
                byte[] wav = Base64.getDecoder().decode(r.audioWavB64);
                WavCodec.Pcm pcm = WavCodec.decode(wav);
                evaluate(WavCodec.toBytes(pcm.samples()), pcm.sampleRate());
            }).exceptionally(t -> {
                fail("사이드카 녹음 실패: " + SpeechClient.describe(t));
                return null;
            });
        } else {
            svc().recorder().endManual();
        }
    }

    /** VAD mode: is the recorder currently inside an utterance? */
    public boolean hearingVoice() {
        return phase == Phase.LISTENING && svc().recorder().isCapturing();
    }

    private void onCaptured(byte[] pcm) {
        if (cancelled) return;
        com.kotobacraft.KotobaCraft.LOGGER.info("[KotobaCraft] captured {} ms of speech", pcm.length * 1000L / (AudioRecorder.SAMPLE_RATE * 2));
        phase = Phase.EVALUATING;
        status = "평가 중…";
        evaluate(pcm, AudioRecorder.SAMPLE_RATE);
    }

    private void evaluate(byte[] pcm, int sampleRate) {
        SpeechClient client = svc().client();
        if (client.isOnline()) {
            EvaluateRequest req = EvaluateRequest.of(prompt, WavCodec.encodeBase64Wav(pcm, sampleRate), cfg());
            client.evaluate(req).whenComplete((resp, err) -> {
                if (err == null) deliver(resp);
                else if (SpeechClient.unwrap(err) instanceof SpeechClient.SpeechException failure
                        && failure.statusCode >= 400 && failure.statusCode < 500) {
                    fail("평가 요청을 처리할 수 없어요: " + failure.getMessage());
                } else {
                    svc().setNotice("평가 실패: " + SpeechClient.describe(err) + " → 오프라인 채점");
                    offline(pcm, sampleRate);
                }
            });
        } else {
            offline(pcm, sampleRate);
        }
    }

    private void offline(byte[] pcm, int sampleRate) {
        if (cfg().offlineBehavior == OfflineBehavior.SKIP) {
            EvaluateResponse r = new EvaluateResponse();
            r.tier = "skipped";
            r.passed = false;
            r.offlineMock = true;
            r.feedbackKo = "음성 엔진 오프라인 — 건너뜀";
            deliver(r);
            return;
        }
        deliver(MockEvaluator.evaluate(WavCodec.toShorts(pcm, pcm.length), sampleRate, prompt));
    }

    private void deliver(EvaluateResponse r) {
        r.softFail = fallback;
        Minecraft.getInstance().execute(() -> {
            if (cancelled) return;
            phase = Phase.DONE;
            status = r.feedbackKo;
            onResult.accept(r);
        });
    }

    private void fail(String msg) {
        Minecraft.getInstance().execute(() -> {
            if (cancelled) return;
            phase = Phase.IDLE;
            svc().setNotice(msg);
            // Listen again automatically instead of waiting for a key press.
            java.util.concurrent.CompletableFuture.delayedExecutor(800, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .execute(() -> Minecraft.getInstance().execute(() -> {
                        if (cancelled) return;
                        if (cfg().micMode == MicMode.PTT && svc().recorder().isOpen()) {
                            phase = Phase.LISTENING;
                            status = msg;
                        } else {
                            start();
                        }
                    }));
        });
    }

    public void cancel() {
        cancelled = true;
        phase = Phase.IDLE;
        svc().recorder().disarm();
        if (sidecarRecording) {
            sidecarRecording = false;
            svc().client().recordStop().exceptionally(t -> null);
        }
    }
}
