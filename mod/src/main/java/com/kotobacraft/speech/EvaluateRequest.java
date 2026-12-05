package com.kotobacraft.speech;

import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.ChallengePrompt;

import java.util.List;

/** POST /evaluate body (CONTRACTS.md §2.2). Serialized with snake_case naming. */
public final class EvaluateRequest {
    public String audioWavB64;
    public String language;
    public String mode;
    public String targetId;
    public String expectedText;
    public String expectedKana;
    public List<String> expectedMorae;
    public int accentNucleus;
    public List<String> expectedContour;
    public List<String> acceptedAliases;
    public List<String> carrierPhrases;
    public String strictness;
    public Double phonemeThreshold;
    public Double pitchWeight;

    public static EvaluateRequest of(ChallengePrompt p, String wavB64, KotobaConfig cfg) {
        EvaluateRequest r = new EvaluateRequest();
        r.audioWavB64 = wavB64;
        r.language = p.language();
        r.mode = p.isPhrase() ? "sentence" : "word";
        r.targetId = p.targetId();
        r.expectedText = p.expectedText();
        r.expectedKana = p.expectedKana();
        r.expectedMorae = p.morae();
        r.accentNucleus = p.accentNucleus();
        r.expectedContour = p.contour();
        r.acceptedAliases = p.aliases();
        r.carrierPhrases = p.carrierPhrases();
        r.strictness = cfg.strictness.wire;
        r.phonemeThreshold = cfg.phonemeThreshold;
        r.pitchWeight = cfg.pitchWeight;
        return r;
    }
}
