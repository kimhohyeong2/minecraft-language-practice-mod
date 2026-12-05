package com.kotobacraft.speech;

import java.util.ArrayList;
import java.util.List;

/** POST /evaluate response (CONTRACTS.md §2.2). Unknown fields are ignored; missing ones keep defaults. */
public final class EvaluateResponse {
    public boolean passed;
    public String tier = "fail";
    public double totalScore;
    public double pronunciationScore;
    public double pitchScore;
    public String recognizedRaw = "";
    public String recognizedKana = "";
    public String matchedTarget = "";
    public List<MoraResult> moraResults = new ArrayList<>();
    public List<Double> f0CurveNormalized = new ArrayList<>();
    public String feedbackKo = "";
    public long latencyMs;
    /** Not part of the wire contract: true when produced by the local offline mock evaluator. */
    public transient boolean offlineMock;
    /** Not part of the wire contract: mock evaluator asks the player to try again (nothing voiced). */
    public transient boolean retry;
    /** Not part of the wire contract: audio came from the no-VAD fallback, so a miss doesn't use up an attempt. */
    public transient boolean softFail;

    public static final class MoraResult {
        public String mora = "";
        public String expectedPitch = "";
        public String measuredPitch = "";
        public double measuredSemitone;
        public boolean ok;
    }

    EvaluateResponse normalize() {
        if (tier == null) tier = passed ? "good" : "fail";
        if (moraResults == null) moraResults = new ArrayList<>();
        if (f0CurveNormalized == null) f0CurveNormalized = new ArrayList<>();
        moraResults.removeIf(java.util.Objects::isNull);
        f0CurveNormalized.removeIf(java.util.Objects::isNull);
        if (feedbackKo == null) feedbackKo = "";
        if (recognizedRaw == null) recognizedRaw = "";
        if (recognizedKana == null) recognizedKana = "";
        if (matchedTarget == null) matchedTarget = "";
        return this;
    }
}
