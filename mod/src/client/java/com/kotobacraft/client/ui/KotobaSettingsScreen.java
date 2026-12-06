package com.kotobacraft.client.ui;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.client.KotobaCraftClient;
import com.kotobacraft.client.voice.SpeechService;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Options;
import com.kotobacraft.core.config.Strictness;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** 言霊設定 (K): strictness preset, scoring sliders, language / learning / mic modes, survival options. */
public final class KotobaSettingsScreen extends Screen {
    private final Screen parent;
    private final KotobaConfig cfg;
    private Slider phoneme, pitch, time;
    private String testStatus = "";
    private long micTestUntil;
    private int px, py, pw, ph;

    public KotobaSettingsScreen(Screen parent) {
        super(Component.literal("言霊設定"));
        this.parent = parent;
        this.cfg = KotobaCraft.config().copy();
    }

    @Override
    protected void init() {
        pw = Math.min(width - 12, 340);
        int rowH = height < 300 ? 21 : 24;
        ph = Math.min(height - 12, 30 + rowH * 10 + 14);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        int colW = (pw - 30) / 2;
        int lx = px + 10, rx = px + 20 + colW;
        int y0 = py + 24;
        int bh = 18;

        // ---- left column: scoring
        addRenderableWidget(cycle(lx, y0, colW, bh, "엄격도", () -> cfg.strictness, v -> {
            cfg.applyPreset(v);
            phoneme.setReal(cfg.phonemeThreshold);
            pitch.setReal(cfg.pitchWeight);
            time.setReal(cfg.timeLimitSec);
        }, Strictness.class, s -> s.wire, "lenient=입문 · balanced=표준 · strict=엄격 · master=마스터(단문장)"));
        phoneme = addRenderableWidget(new Slider(lx, y0 + rowH, colW, bh, "발음 임계값", 0.50, 1.00, 0.01, cfg.phonemeThreshold,
                v -> cfg.phonemeThreshold = v, v -> String.format("%.2f", v)));
        pitch = addRenderableWidget(new Slider(lx, y0 + rowH * 2, colW, bh, "억양 가중치", 0.0, 1.0, 0.05, cfg.pitchWeight,
                v -> cfg.pitchWeight = v, v -> String.format("%.2f", v)));
        time = addRenderableWidget(new Slider(lx, y0 + rowH * 3, colW, bh, "제한 시간", 4, 30, 1, cfg.timeLimitSec,
                v -> cfg.timeLimitSec = (int) Math.round(v), v -> (int) Math.round(v) + "초"));
        addRenderableWidget(new Slider(lx, y0 + rowH * 4, colW, bh, "쿨타임 배율", 0.25, 4.0, 0.05, cfg.cooldownScale,
                v -> cfg.cooldownScale = v, v -> String.format("×%.2f", v)));
        addRenderableWidget(new Slider(lx, y0 + rowH * 5, colW, bh, "도전 횟수", 1, 3, 1, cfg.attemptsPerChallenge,
                v -> cfg.attemptsPerChallenge = (int) Math.round(v), v -> (int) Math.round(v) + "회"));

        // ---- right column: modes
        addRenderableWidget(cycle(rx, y0, colW, bh, "언어", () -> cfg.languageMix, v -> cfg.languageMix = v,
                Options.LanguageMix.class, v -> v.wire, "ja_only / ja_80_en_20 / en_only"));
        addRenderableWidget(cycle(rx, y0 + rowH, colW, bh, "학습", () -> cfg.learningMode, v -> cfg.learningMode = v,
                Options.LearningMode.class, v -> v.wire, "word=단어만 · auto_phrase=Lv.2부터 단문장 · phrase=단문장만"));
        addRenderableWidget(cycle(rx, y0 + rowH * 2, colW, bh, "마이크", () -> cfg.micMode, v -> cfg.micMode = v,
                Options.MicMode.class, v -> v.wire, "vad=자동 감지(추천) · ptt=키 누르고 말하기(조작 설정에서 키 지정) · sidecar_fallback=사이드카 자동 녹음"));
        addRenderableWidget(cycle(rx, y0 + rowH * 3, colW, bh, "인챈트 보호", () -> cfg.enchantedProtectMode, v -> cfg.enchantedProtectMode = v,
                Options.ProtectMode.class, v -> v.wire, "vanish=완전 소멸(하드코어) · seal=언령 봉인(말할 때까지 사용 불가)"));
        addRenderableWidget(cycle(rx, y0 + rowH * 4, colW, bh, "HUD", () -> cfg.hudAnchor, v -> cfg.hudAnchor = v,
                Options.HudAnchor.class, v -> v.wire, "챌린지 카드 위치"));
        addRenderableWidget(cycle(rx, y0 + rowH * 5, colW, bh, "오프라인", () -> cfg.offlineBehavior, v -> cfg.offlineBehavior = v,
                Options.OfflineBehavior.class, v -> v.wire, "음성 엔진이 꺼져 있을 때: mock=로컬 억양 채점 · skip=건너뛰기"));

        // ---- toggles
        int ty = y0 + rowH * 6;
        int tw = (pw - 20 - 9) / 4;
        addRenderableWidget(toggle(px + 10, ty, tw, bh, "자동TTS", () -> cfg.autoPlayTts, v -> cfg.autoPlayTts = v));
        addRenderableWidget(toggle(px + 13 + tw, ty, tw, bh, "몹 외침", () -> cfg.mobShoutEnabled, v -> cfg.mobShoutEnabled = v));
        addRenderableWidget(toggle(px + 16 + 2 * tw, ty, tw, bh, "보물", () -> cfg.luckyChallengeEnabled, v -> cfg.luckyChallengeEnabled = v));
        addRenderableWidget(toggle(px + 19 + 3 * tw, ty, tw, bh, "흥정", () -> cfg.villagerHaggleEnabled, v -> cfg.villagerHaggleEnabled = v));

        // ---- this world on/off (stored per world on the server side)
        worldButton = addRenderableWidget(Button.builder(Component.literal(worldLabel()), b -> {
            if (com.kotobacraft.client.KotobaCraftClient.worldKnown && com.kotobacraft.client.KotobaCraftClient.worldCanToggle)
                com.kotobacraft.client.KotobaCraftClient.requestWorldEnabled(!com.kotobacraft.server.WorldToggle.enabled());
        }).bounds(px + 10, y0 + rowH * 7, pw - 20 - 93, bh).build());
        // ---- companion ユキ on/off (N1): applied on the server when the settings are sent (on close)
        addRenderableWidget(toggle(px + pw - 100, y0 + rowH * 7, 90, bh, "동료 표시", () -> cfg.companion, v -> cfg.companion = v))
                .setTooltip(Tooltip.create(Component.literal("따라다니는 동료 ユキ를 표시합니다. 우클릭하면 대화 연습!")));

        // ---- microphone: device + sensitivity (live meter is drawn next to the status line)
        devices = new java.util.ArrayList<>();
        devices.add("");
        devices.addAll(com.kotobacraft.audio.AudioRecorder.captureDevices());
        devices.remove("Default Audio Device");
        if (!devices.contains(cfg.micDevice)) devices.add(cfg.micDevice);
        Button dev = Button.builder(Component.literal(deviceLabel()), b -> {
            int i = devices.indexOf(cfg.micDevice);
            cfg.micDevice = devices.get((i + 1) % devices.size());
            b.setMessage(Component.literal(deviceLabel()));
            SpeechService.get().recorder().configure(cfg.micDevice, cfg.micSensitivity);
            SpeechService.get().recorder().open();
        }).bounds(lx, y0 + rowH * 8, colW, bh).build();
        dev.setTooltip(Tooltip.create(Component.literal("눌러서 입력 장치 바꾸기. 아래 막대가 말할 때 움직이는 장치를 고르세요.")));
        addRenderableWidget(dev);
        Slider sens = new Slider(rx, y0 + rowH * 8, colW, bh, "마이크 감도", 0.25, 4.0, 0.25, cfg.micSensitivity,
                v -> {
                    cfg.micSensitivity = v;
                    SpeechService.get().recorder().configure(cfg.micDevice, v);
                }, v -> String.format("×%.2f", v));
        sens.setTooltip(Tooltip.create(Component.literal("말해도 반응이 없으면 올리고, 잡음에 반응하면 내리세요. 막대가 노란 선을 넘어야 말소리로 인식돼요.")));
        addRenderableWidget(sens);
        SpeechService.get().recorder().configure(cfg.micDevice, cfg.micSensitivity);
        SpeechService.get().recorder().open();

        // ---- bottom buttons
        int by = y0 + rowH * 9;
        int b3 = (pw - 29) / 4;
        addRenderableWidget(Button.builder(Component.literal("엔진 테스트"), b -> testSidecar()).bounds(px + 10, by, b3, bh).build());
        addRenderableWidget(Button.builder(Component.literal("마이크 테스트"), b -> testMic()).bounds(px + 13 + b3, by, b3, bh).build());
        Button shop = Button.builder(Component.literal("言霊 상점"), b -> minecraft.gui.setScreen(new ShopScreen(this)))
                .bounds(px + 16 + 2 * b3, by, b3, bh).build();
        shop.setTooltip(Tooltip.create(Component.literal("챌린지로 모은 포인트로 아이템·구조물 위치를 사요. (단축키 " + com.kotobacraft.client.KotobaKeys.label(com.kotobacraft.client.KotobaKeys.SHOP) + ")")));
        addRenderableWidget(shop);
        addRenderableWidget(Button.builder(Component.literal("완료"), b -> onClose()).bounds(px + 19 + 3 * b3, by, b3, bh).build());
    }

    private Button worldButton;
    private java.util.List<String> devices = new java.util.ArrayList<>();

    private String deviceLabel() {
        String d = cfg.micDevice == null || cfg.micDevice.isEmpty() ? "시스템 기본" : cfg.micDevice;
        return "마이크: " + d;
    }

    private static String worldLabel() {
        if (!com.kotobacraft.client.KotobaCraftClient.worldKnown) return "이 월드: 월드에 들어가면 켜고 끌 수 있어요";
        boolean on = com.kotobacraft.server.WorldToggle.enabled();
        if (!com.kotobacraft.client.KotobaCraftClient.worldCanToggle) return "이 월드: " + (on ? "켜짐" : "꺼짐") + " (주인/OP만 변경)";
        return on ? "이 월드: 켜짐 — 눌러서 끄기" : "이 월드: 꺼짐 — 눌러서 켜기";
    }

    @Override
    public void tick() {
        super.tick();
        if (worldButton != null) {
            worldButton.setMessage(Component.literal(worldLabel()));
            worldButton.active = com.kotobacraft.client.KotobaCraftClient.worldKnown && com.kotobacraft.client.KotobaCraftClient.worldCanToggle;
        }
    }

    private void testSidecar() {
        testStatus = "연결 중… " + cfg.sidecarUrl;
        SpeechService svc = SpeechService.get();
        svc.client().setBaseUrl(cfg.sidecarUrl);
        svc.client().health().whenComplete((h, err) -> testStatus = err == null && h != null && h.ok
                ? "OK v" + h.version + " · " + h.asrBackend + " / " + h.pitchBackend + (h.modelsReady ? "" : " (모델 준비 중)")
                : "오프라인: " + svc.client().lastError());
        svc.ensureSidecar();
    }

    private void testMic() {
        SpeechService svc = SpeechService.get();
        if (svc.recorder().open()) {
            micTestUntil = System.currentTimeMillis() + 6000;
            testStatus = "말해 보세요 — 파형/피치가 보이면 정상";
        } else {
            testStatus = "마이크 오류: " + svc.recorder().lastError() + " (시스템 설정 > 개인정보 > 마이크 권한)";
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractBackground(g, mouseX, mouseY, partial);
        KotobaDraw.panel(g, px, py, pw, ph, KotobaDraw.CONTAINER);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractRenderState(g, mouseX, mouseY, partial);
        Font f = font;
        g.text(f, "言霊設定 · KotobaCraft", px + 10, py + 9, 0xFF404040, false);
        String preset = String.format("p≥%.2f · w=%.2f · pitch≥%.2f", cfg.phonemeThreshold, cfg.pitchWeight, cfg.strictness.pitchPassMin);
        g.text(f, preset, px + pw - 10 - f.width(preset), py + 9, 0xFF606060, false);
        String status = testStatus.isEmpty() ? KotobaBookScreen.sidecarStatus() : testStatus;
        g.text(f, f.plainSubstrByWidth(status, pw - 20), px + 10, py + ph - 12, 0xFF404040, false);
        // live mic meter: green bar = current loudness, yellow line = speech-detection threshold
        {
            SpeechService svc = SpeechService.get();
            int mx = px + pw - 110, my = py + ph - 46, mw = 100, mh = 8;
            KotobaDraw.inset(g, mx, my, mw, mh, 0xFF101418);
            double scale = 0.08; // full bar = 0.08 RMS
            double lvl = Math.min(1.0, svc.recorder().currentLevel() / scale);
            double th = Math.min(1.0, svc.recorder().currentThreshold() / scale);
            int lw = (int) Math.round((mw - 2) * lvl);
            boolean over = svc.recorder().currentLevel() >= svc.recorder().currentThreshold();
            g.fill(mx + 1, my + 1, mx + 1 + lw, my + mh - 1, over ? 0xFF4FD16A : 0xFF2E6B3A);
            int tx = mx + 1 + (int) Math.round((mw - 2) * th);
            g.fill(tx, my - 1, tx + 1, my + mh + 1, 0xFFFFC72C);
            g.text(f, svc.recorder().isOpen() ? "마이크" : "마이크 꺼짐", mx - f.width("마이크 꺼짐") - 4, my, 0xFF404040, false);
        }
        if (System.currentTimeMillis() < micTestUntil) {
            SpeechService svc = SpeechService.get();
            int ox = px + pw - 110, oy = py + ph - 32, ow = 100, oh = 16;
            KotobaDraw.inset(g, ox, oy, ow, oh, 0xFF101418);
            KotobaDraw.waveform(g, ox + 1, oy + 1, ow - 2, oh - 2, svc.recorder().levelHistory(), 0xFF4FD16A);
            KotobaDraw.curve(g, ox + 1, oy + 1, ow - 2, oh - 2, KotobaDraw.hzToSemitones(svc.recorder().pitchHistory()), 8, KotobaDraw.CYAN);
        }
    }

    @Override
    public void onClose() {
        KotobaCraft.setConfig(cfg);
        SpeechService.get().applyConfig(cfg);
        KotobaCraftClient.sendSettings();
        minecraft.gui.setScreen(parent);
    }

    // ------------------------------------------------------------------ widgets

    private <E extends Enum<E>> Button cycle(int x, int y, int w, int h, String label, Supplier<E> get, java.util.function.Consumer<E> set,
                                             Class<E> type, Function<E, String> name, String help) {
        Button b = Button.builder(Component.literal(label + ": " + name.apply(get.get())), btn -> {
            E next = Options.next(get.get());
            set.accept(next);
            btn.setMessage(Component.literal(label + ": " + name.apply(get.get())));
        }).bounds(x, y, w, h).build();
        b.setTooltip(Tooltip.create(Component.literal(help)));
        return b;
    }

    private Button toggle(int x, int y, int w, int h, String label, Supplier<Boolean> get, java.util.function.Consumer<Boolean> set) {
        return Button.builder(Component.literal(label + (get.get() ? " ON" : " OFF")), btn -> {
            set.accept(!get.get());
            btn.setMessage(Component.literal(label + (get.get() ? " ON" : " OFF")));
        }).bounds(x, y, w, h).build();
    }

    static final class Slider extends AbstractSliderButton {
        private final String label;
        private final double min, max, step;
        private final DoubleConsumer setter;
        private final DoubleFunction<String> fmt;

        Slider(int x, int y, int w, int h, String label, double min, double max, double step, double current,
               DoubleConsumer setter, DoubleFunction<String> fmt) {
            super(x, y, w, h, Component.empty(), (current - min) / (max - min));
            this.label = label;
            this.min = min;
            this.max = max;
            this.step = step;
            this.setter = setter;
            this.fmt = fmt;
            updateMessage();
        }

        double real() {
            double v = min + value * (max - min);
            return Math.max(min, Math.min(max, Math.round(v / step) * step));
        }

        void setReal(double v) {
            value = Math.max(0, Math.min(1, (v - min) / (max - min)));
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            if (fmt != null) setMessage(Component.literal(label + ": " + fmt.apply(real())));
        }

        @Override
        protected void applyValue() {
            setter.accept(real());
        }
    }
}
