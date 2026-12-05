package com.kotobacraft.core.config;

import com.google.gson.annotations.SerializedName;

/** Small enum options used by {@link KotobaConfig}. Each has a stable lowercase wire name. */
public final class Options {
    private Options() {}

    public enum LanguageMix {
        @SerializedName("ja_only") JA_ONLY("ja_only", 1.0),
        @SerializedName("ja_80_en_20") JA_80_EN_20("ja_80_en_20", 0.8),
        @SerializedName("en_only") EN_ONLY("en_only", 0.0);
        public final String wire;
        public final double japaneseRatio;
        LanguageMix(String wire, double japaneseRatio) { this.wire = wire; this.japaneseRatio = japaneseRatio; }
    }

    public enum LearningMode {
        @SerializedName("word") WORD("word"),
        @SerializedName("auto_phrase") AUTO_PHRASE("auto_phrase"),
        @SerializedName("phrase") PHRASE("phrase");
        public final String wire;
        LearningMode(String wire) { this.wire = wire; }
    }

    public enum MicMode {
        @SerializedName("vad") VAD("vad"),
        @SerializedName("ptt") PTT("ptt"),
        @SerializedName("sidecar_fallback") SIDECAR_FALLBACK("sidecar_fallback");
        public final String wire;
        MicMode(String wire) { this.wire = wire; }
    }

    /** What happens to an enchanted item when its challenge is failed. */
    public enum ProtectMode {
        @SerializedName("vanish") VANISH("vanish"),
        @SerializedName("seal") SEAL("seal");
        public final String wire;
        ProtectMode(String wire) { this.wire = wire; }
    }

    public enum HudAnchor {
        @SerializedName("top_center") TOP_CENTER("top_center"),
        @SerializedName("top_left") TOP_LEFT("top_left"),
        @SerializedName("top_right") TOP_RIGHT("top_right");
        public final String wire;
        HudAnchor(String wire) { this.wire = wire; }
    }

    /** Behaviour when the speech sidecar is unreachable. */
    public enum OfflineBehavior {
        /** Local energy/F0-based mock evaluation (never hard-fails a spoken attempt). */
        @SerializedName("mock") MOCK("mock"),
        /** Skip the challenge: item kept, no mastery change, short retry cooldown. */
        @SerializedName("skip") SKIP("skip");
        public final String wire;
        OfflineBehavior(String wire) { this.wire = wire; }
    }

    public static <E extends Enum<E>> E next(E value) {
        E[] all = value.getDeclaringClass().getEnumConstants();
        return all[(value.ordinal() + 1) % all.length];
    }
}
