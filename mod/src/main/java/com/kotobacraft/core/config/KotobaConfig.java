package com.kotobacraft.core.config;

import com.kotobacraft.core.Json;
import com.kotobacraft.core.config.Options.*;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * KotobaCraft configuration ({@code config/kotobacraft.json}). Pure Java so it can be unit tested.
 * Unknown / missing JSON fields fall back to the defaults declared here, and {@link #sanitize()} clamps ranges.
 */
public final class KotobaConfig {
    /** Where the install script puts the speech engine: {@code ~/.kotobacraft} (Windows: {@code %USERPROFILE%\\.kotobacraft}). */
    public static final String DEFAULT_HOME = defaultHome();
    public static final String DEFAULT_ENGINE_DIR = DEFAULT_HOME + "/speech-engine";

    private static String defaultHome() {
        String env = System.getenv("KOTOBACRAFT_HOME");
        if (env != null && !env.isBlank()) return env.trim();
        return System.getProperty("user.home", ".") + "/.kotobacraft";
    }

    // --- scoring (sent to /evaluate) ---
    public Strictness strictness = Strictness.LENIENT;
    public double phonemeThreshold = Strictness.LENIENT.phonemeThreshold;
    public double pitchWeight = Strictness.LENIENT.pitchWeight;
    public int timeLimitSec = Strictness.LENIENT.defaultTimeLimitSec;
    public int attemptsPerChallenge = 2;

    // --- learning ---
    public LanguageMix languageMix = LanguageMix.JA_ONLY;
    public LearningMode learningMode = LearningMode.AUTO_PHRASE;
    /** Mastery level from which AUTO_PHRASE upgrades a word challenge to a short sentence. */
    public int autoPhraseMinLevel = 2;

    // --- SRS / survival ---
    public double cooldownScale = 1.0;
    public ProtectMode enchantedProtectMode = ProtectMode.VANISH;
    public int consecutiveFailsForDebuff = 2;
    public boolean mobShoutEnabled = true;
    public int mobShoutCooldownSec = 120;
    public boolean luckyChallengeEnabled = true;
    public double luckyChance = 0.06;
    public boolean villagerHaggleEnabled = true;
    public int villagerHaggleCooldownSec = 300;

    // --- audio / sidecar ---
    public MicMode micMode = MicMode.VAD;
    public double vadThreshold = 0.006;
    /** Capture device name as Java Sound lists it; empty = the system default input. */
    public String micDevice = "";
    /** 0.25 (needs a loud voice) .. 4 (picks up whispers): divides the speech-detection threshold. */
    public double micSensitivity = 1.0;
    public int ttsRate = 175;
    public boolean autoPlayTts = false;
    public String sidecarUrl = "http://127.0.0.1:28765";
    public boolean sidecarAutoStart = true;
    public String sidecarWorkingDir = DEFAULT_ENGINE_DIR;
    public List<String> sidecarCommand = new ArrayList<>(List.of(".venv/bin/python", "-m", "kotoba_speech.server"));
    public OfflineBehavior offlineBehavior = OfflineBehavior.MOCK;

    // --- data / ui ---
    public String externalLexiconPath = "";
    public HudAnchor hudAnchor = HudAnchor.TOP_CENTER;
    public double hudScale = 1.0;
    public double textScale = 1.25;
    /** Render Japanese (headline, furigana, phrases) with the bundled Noto Sans JP font instead of the pixel font. */
    public boolean jpFont = true;

    // --- companion (N1) ---
    /** Show the companion ユキ who follows you (U settings "동료 표시"). */
    public boolean companion = true;
    /** Companion uses the slim (Alex-style) arm model. */
    public boolean companionSlim = true;

    /** Applies a preset: thresholds, pitch weight and default time limit. */
    public void applyPreset(Strictness preset) {
        strictness = preset;
        phonemeThreshold = preset.phonemeThreshold;
        pitchWeight = preset.pitchWeight;
        timeLimitSec = preset.defaultTimeLimitSec;
    }

    /** MASTER implies sentence-centred play when the player chose AUTO_PHRASE. */
    public LearningMode effectiveLearningMode() {
        if (strictness == Strictness.MASTER && learningMode == LearningMode.AUTO_PHRASE) return LearningMode.PHRASE;
        return learningMode;
    }

    public KotobaConfig sanitize() {
        if (strictness == null) strictness = Strictness.LENIENT;
        if (languageMix == null) languageMix = LanguageMix.JA_ONLY;
        if (learningMode == null) learningMode = LearningMode.AUTO_PHRASE;
        if (micMode == null) micMode = MicMode.VAD;
        if (enchantedProtectMode == null) enchantedProtectMode = ProtectMode.VANISH;
        if (hudAnchor == null) hudAnchor = HudAnchor.TOP_CENTER;
        if (offlineBehavior == null) offlineBehavior = OfflineBehavior.MOCK;
        if (sidecarWorkingDir == null || sidecarWorkingDir.isBlank()) sidecarWorkingDir = DEFAULT_ENGINE_DIR;
        if (sidecarCommand == null || sidecarCommand.isEmpty()) sidecarCommand = new ArrayList<>(List.of(".venv/bin/python", "-m", "kotoba_speech.server"));
        if (sidecarUrl == null || sidecarUrl.isBlank()) sidecarUrl = "http://127.0.0.1:28765";
        phonemeThreshold = clamp(phonemeThreshold, 0.30, 1.00);
        pitchWeight = clamp(pitchWeight, 0.0, 1.0);
        timeLimitSec = (int) clamp(timeLimitSec, 4, 60);
        attemptsPerChallenge = (int) clamp(attemptsPerChallenge, 1, 5);
        autoPhraseMinLevel = (int) clamp(autoPhraseMinLevel, 0, 5);
        cooldownScale = clamp(cooldownScale, 0.1, 10.0);
        consecutiveFailsForDebuff = (int) clamp(consecutiveFailsForDebuff, 1, 10);
        mobShoutCooldownSec = (int) clamp(mobShoutCooldownSec, 10, 3600);
        luckyChance = clamp(luckyChance, 0.0, 1.0);
        villagerHaggleCooldownSec = (int) clamp(villagerHaggleCooldownSec, 10, 7200);
        vadThreshold = clamp(vadThreshold, 0.002, 0.5);
        if (micDevice == null) micDevice = "";
        micSensitivity = clamp(micSensitivity, 0.25, 4.0);
        ttsRate = (int) clamp(ttsRate, 80, 400);
        hudScale = clamp(hudScale, 0.5, 2.0);
        textScale = clamp(textScale, 1.0, 2.0);
        return this;
    }

    public KotobaConfig copy() {
        return fromJson(toJson());
    }

    public String toJson() {
        return Json.PRETTY.toJson(this);
    }

    public static KotobaConfig fromJson(String json) {
        KotobaConfig c = Json.PRETTY.fromJson(json, KotobaConfig.class);
        return (c == null ? new KotobaConfig() : c).sanitize();
    }

    /** Loads config, creating the file with defaults when missing or unreadable (a broken file is backed up). */
    public static KotobaConfig load(Path file) {
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                KotobaConfig c = Json.PRETTY.fromJson(r, KotobaConfig.class);
                if (c != null) {
                    c.sanitize();
                    c.save(file); // rewrite to add newly introduced keys
                    return c;
                }
            } catch (Exception e) {
                try {
                    Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                }
            }
        }
        KotobaConfig c = new KotobaConfig();
        c.save(file);
        return c;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                Json.PRETTY.toJson(this, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            System.err.println("[KotobaCraft] Failed to save config " + file + ": " + e);
        }
    }

    static double clamp(double v, double lo, double hi) {
        if (Double.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
