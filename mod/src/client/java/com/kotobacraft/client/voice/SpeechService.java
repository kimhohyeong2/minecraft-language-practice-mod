package com.kotobacraft.client.voice;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.audio.AudioRecorder;
import com.kotobacraft.audio.TtsPlayer;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.speech.SidecarLauncher;
import com.kotobacraft.speech.SpeechClient;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

/** Client singleton owning the sidecar HTTP client, the sidecar process (if we started it) and the microphone. */
public final class SpeechService {
    private static final SpeechService INSTANCE = new SpeechService();

    private final SpeechClient client = new SpeechClient(KotobaCraft.config().sidecarUrl);
    private final SidecarLauncher launcher = new SidecarLauncher();
    private final AudioRecorder recorder = new AudioRecorder();
    private boolean autoStartTried;
    private long startingSinceMs;
    private long lastPollMs;
    private volatile String notice = "";

    public static SpeechService get() {
        return INSTANCE;
    }

    public SpeechClient client() { return client; }
    public AudioRecorder recorder() { return recorder; }
    public String notice() { return notice; }
    public void setNotice(String n) { notice = n == null ? "" : n; }

    public void applyConfig(KotobaConfig cfg) {
        client.setBaseUrl(cfg.sidecarUrl);
        recorder.configure(cfg.micDevice, cfg.micSensitivity);
        client.health();
    }

    /** Called every client tick: periodic health polling (fast while the sidecar is starting up). */
    public void tick() {
        long now = System.currentTimeMillis();
        boolean starting = client.status() == SpeechClient.Status.STARTING;
        long interval = starting ? 1000 : (client.isOnline() ? 15_000 : 10_000);
        if (now - lastPollMs < interval) return;
        lastPollMs = now;
        client.health().whenComplete((h, err) -> {
            if (err == null && h != null && h.ok) {
                if (starting) notice = "음성 엔진 연결됨 (" + h.asrBackend + " / " + h.pitchBackend + ")";
            } else if (starting && System.currentTimeMillis() - startingSinceMs > 25_000) {
                // give up waiting; fall back to offline mode
                notice = "음성 엔진 시작 실패 — 오프라인 모드. 로그: logs/kotobacraft-sidecar.log";
                forceOffline();
            }
        });
    }

    private void forceOffline() {
        client.markOffline();
    }

    /** If offline, try once per session to launch {@code speech-engine} (graceful: notices only, never throws). */
    public void ensureSidecar() {
        if (client.isOnline() || client.status() == SpeechClient.Status.STARTING) return;
        KotobaConfig cfg = KotobaCraft.config();
        if (!cfg.sidecarAutoStart || autoStartTried) {
            if (!client.isOnline()) notice = "음성 엔진 오프라인 — " + (cfg.offlineBehavior.wire.equals("mock") ? "로컬 억양 모의 채점" : "챌린지 건너뜀");
            return;
        }
        autoStartTried = true;
        client.health().whenComplete((h, err) -> {
            if (err == null && h != null && h.ok) return;
            Path log = FabricLoader.getInstance().getGameDir().resolve("logs").resolve("kotobacraft-sidecar.log");
            Path dir = SidecarLauncher.resolveWorkingDir(cfg.sidecarWorkingDir, KotobaConfig.DEFAULT_ENGINE_DIR);
            boolean ok = launcher.tryStart(dir, cfg.sidecarCommand, log);
            KotobaCraft.LOGGER.info("Sidecar auto-start: {}", launcher.lastMessage());
            if (ok) {
                client.markStarting();
                startingSinceMs = System.currentTimeMillis();
                lastPollMs = 0;
                notice = "음성 엔진 시작 중… (" + cfg.sidecarUrl + ")";
            } else {
                notice = "음성 엔진 오프라인: " + launcher.lastMessage();
            }
        });
    }

    /** Native TTS via sidecar; macOS {@code say} fallback when offline. */
    public void speak(String language, String text) {
        KotobaConfig cfg = KotobaCraft.config();
        client.tts(language, text, cfg.ttsRate)
                .thenAccept(wav -> {
                    long ms = 1500;
                    try {
                        var pcm = com.kotobacraft.audio.WavCodec.decode(wav);
                        ms = pcm.samples().length * 1000L / Math.max(1, pcm.sampleRate());
                    } catch (Exception ignored) {
                    }
                    recorder.suppressFor(ms + 400);
                    TtsPlayer.playWav(wav);
                })
                .exceptionally(t -> {
                    recorder.suppressFor(2000);
                    if (!TtsPlayer.sayFallback(language, text, cfg.ttsRate)) notice = "TTS 사용 불가: " + SpeechClient.describe(t);
                    return null;
                });
    }

    public void shutdown() {
        recorder.close();
        launcher.stop();
    }
}
