package com.kotobacraft.audio;

import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.speech.EvaluateResponse;

import java.util.List;

/**
 * Offline fallback used when the speech sidecar is not running. It cannot check pronunciation, so it never fails a
 * voiced attempt: it measures local F0 and grades the pitch contour only (Perfect if the contour matches).
 */
public final class MockEvaluator {
    private MockEvaluator() {}

    public static EvaluateResponse evaluate(short[] pcm, int sampleRate, ChallengePrompt prompt) {
        EvaluateResponse r = new EvaluateResponse();
        r.offlineMock = true;
        r.recognizedRaw = "(offline)";
        float[] hz = PitchTracker.track(pcm, sampleRate, 40, 10);
        int voiced = PitchTracker.voicedCount(hz);
        if (voiced < 15) {
            r.retry = true;
            r.passed = false;
            r.tier = "retry";
            r.feedbackKo = "목소리가 잘 안 들렸어요. 조금 더 크게 다시 말해 보세요.";
            return r;
        }
        double[] st = PitchTracker.voicedSemitones(hz);
        List<String> expected = prompt.contour();
        double pitch = expected.size() >= 2 ? PitchTracker.contourScore(st, expected) : 0.7;
        r.pronunciationScore = 0.75;
        r.pitchScore = pitch;
        r.totalScore = 0.65 * r.pronunciationScore + 0.35 * pitch;
        r.passed = true;
        r.tier = expected.size() >= 2 && pitch >= 0.85 ? "perfect" : "good";
        for (double v : PitchTracker.resample(st, 24)) r.f0CurveNormalized.add(Math.round(v * 100) / 100.0);
        double[] seg = PitchTracker.segmentMeans(st, expected.size());
        List<String> measured = PitchTracker.labels(seg);
        for (int i = 0; i < expected.size(); i++) {
            EvaluateResponse.MoraResult m = new EvaluateResponse.MoraResult();
            m.mora = i < prompt.morae().size() ? prompt.morae().get(i) : "";
            m.expectedPitch = expected.get(i);
            m.measuredPitch = i < measured.size() ? measured.get(i) : "";
            m.measuredSemitone = i < seg.length ? Math.round(seg[i] * 100) / 100.0 : 0;
            m.ok = m.expectedPitch.equals(m.measuredPitch);
            r.moraResults.add(m);
        }
        r.feedbackKo = "오프라인 모드(사이드카 미실행): 발음은 채점하지 못했고 억양만 로컬로 측정했어요. 억양 일치도 "
                + Math.round(pitch * 100) + "%";
        return r;
    }
}
