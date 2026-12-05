package com.kotobacraft.audio;

import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.speech.EvaluateResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AudioDspTest {
    static final int SR = 16_000;

    static short[] tone(double[] hzPerSegment, double segSec, double amp) {
        int segN = (int) (segSec * SR);
        short[] out = new short[segN * hzPerSegment.length];
        double phase = 0;
        for (int s = 0; s < hzPerSegment.length; s++) {
            for (int i = 0; i < segN; i++) {
                double hz = hzPerSegment[s];
                phase += 2 * Math.PI * hz / SR;
                // a little harmonic content, like a voice
                double v = Math.sin(phase) + 0.4 * Math.sin(2 * phase) + 0.2 * Math.sin(3 * phase);
                out[s * segN + i] = (short) (v / 1.6 * amp * 32767);
            }
        }
        return out;
    }

    @Test
    void wavEncodeDecodeRoundTrip() {
        short[] s = tone(new double[]{220}, 0.1, 0.5);
        byte[] wav = WavCodec.encodePcm16(WavCodec.toBytes(s), SR, 1);
        assertEquals(44 + s.length * 2, wav.length);
        assertEquals('R', wav[0]);
        assertEquals('W', wav[8]);
        WavCodec.Pcm back = WavCodec.decode(wav);
        assertEquals(SR, back.sampleRate());
        assertArrayEquals(s, back.samples());
        assertThrows(IllegalArgumentException.class, () -> WavCodec.decode(new byte[]{1, 2, 3}));
    }

    @Test
    void prerollKeepsNewest400ms() {
        PcmRingBuffer rb = PcmRingBuffer.forMillis(400, SR);
        assertEquals(12_800, rb.capacity());
        byte[] chunk = new byte[640];
        for (int i = 0; i < 30; i++) { // 600 ms of frames tagged with their index
            java.util.Arrays.fill(chunk, (byte) i);
            rb.write(chunk, 0, chunk.length);
        }
        byte[] snap = rb.snapshot();
        assertEquals(12_800, snap.length);
        assertEquals(10, snap[0], "oldest retained frame is #10 (frames 10..29 = 400 ms)");
        assertEquals(29, snap[snap.length - 1]);
    }

    @Test
    void vadDetectsUtteranceAndIgnoresClicks() {
        VadDetector v = new VadDetector(0.02, 20);
        for (int i = 0; i < 20; i++) assertEquals(VadDetector.Event.NONE, v.feed(0.003));
        // short click: 2 frames loud -> not speech
        v.feed(0.3);
        v.feed(0.3);
        assertEquals(VadDetector.Event.NONE, v.feed(0.003));
        assertFalse(v.inSpeech());
        // real utterance: 0.5 s voiced, then silence
        VadDetector.Event start = VadDetector.Event.NONE;
        for (int i = 0; i < 25; i++) {
            VadDetector.Event e = v.feed(0.15);
            if (e == VadDetector.Event.SPEECH_START) start = e;
        }
        assertEquals(VadDetector.Event.SPEECH_START, start);
        VadDetector.Event end = VadDetector.Event.NONE;
        for (int i = 0; i < 60 && end == VadDetector.Event.NONE; i++) end = v.feed(0.002);
        assertEquals(VadDetector.Event.SPEECH_END, end);
    }

    @Test
    void pitchTrackerFindsF0() {
        for (double hz : new double[]{110, 200, 320}) {
            short[] s = tone(new double[]{hz}, 0.05, 0.6);
            float f0 = PitchTracker.estimateF0(s, 0, 640, SR);
            assertEquals(hz, f0, hz * 0.04, "f0 for " + hz);
        }
        assertEquals(0f, PitchTracker.estimateF0(new short[640], 0, 640, SR), "silence is unvoiced");
    }

    @Test
    void contourScoreSeparatesHeibanFromAtamadaka() {
        List<String> lhh = List.of("L", "H", "H"); // りんご (heiban)
        double[] rising = PitchTracker.voicedSemitones(PitchTracker.track(tone(new double[]{160, 210, 212}, 0.18, 0.5), SR, 40, 10));
        double[] falling = PitchTracker.voicedSemitones(PitchTracker.track(tone(new double[]{230, 165, 160}, 0.18, 0.5), SR, 40, 10));
        double good = PitchTracker.contourScore(rising, lhh);
        double bad = PitchTracker.contourScore(falling, lhh);
        assertTrue(good >= 0.99, "rising L-H-H matches, got " + good);
        assertTrue(bad <= 0.5, "falling H-L-L must not match L-H-H's rise, got " + bad);
        assertTrue(PitchTracker.contourScore(falling, List.of("H", "L", "L")) >= 0.99, "falling matches atamadaka H-L-L");
        assertEquals(24, PitchTracker.resample(rising, 24).length);
        assertEquals(List.of("L", "H", "H"), PitchTracker.labels(PitchTracker.segmentMeans(rising, 3)));
    }

    @Test
    void mockEvaluatorGradesPitchOnlyAndAsksRetryOnSilence() {
        ChallengePrompt p = new ChallengePrompt("minecraft:apple", "food", "ja", "word", "林檎", "りんご", "사과",
                List.of("り", "ん", "ご"), List.of("L", "H", "H"), 0, "りんご", "りんご", List.of(), List.of(), "りんご");
        EvaluateResponse silent = MockEvaluator.evaluate(new short[SR], SR, p);
        assertTrue(silent.retry);
        assertFalse(silent.passed);
        EvaluateResponse r = MockEvaluator.evaluate(tone(new double[]{160, 210, 212}, 0.18, 0.5), SR, p);
        assertTrue(r.passed);
        assertTrue(r.offlineMock);
        assertEquals("perfect", r.tier);
        assertEquals(3, r.moraResults.size());
        assertEquals(24, r.f0CurveNormalized.size());
    }

    @Test
    void vadSeededWithRoomNoiseIgnoresBackgroundButHearsSpeech() {
        VadDetector noisy = new VadDetector(0.012, 20);
        noisy.seedNoiseFloor(0.02); // game audio / fan already in the room
        for (int i = 0; i < 50; i++) assertEquals(VadDetector.Event.NONE, noisy.feed(0.03), "background must not count as speech");
        VadDetector.Event ev = VadDetector.Event.NONE;
        for (int i = 0; i < 5 && ev == VadDetector.Event.NONE; i++) ev = noisy.feed(0.2);
        assertEquals(VadDetector.Event.SPEECH_START, ev, "real speech still starts a capture");
    }

    @Test
    void vadKeepsHearingSpeechEvenAfterLoudRoom() {
        VadDetector v = new VadDetector(0.012, 20);
        v.seedNoiseFloor(0.08); // estimate polluted by talking/game audio
        assertTrue(v.threshold() <= 0.04 + 1e-9, "threshold is capped");
        // a long stretch of medium sound must not teach the detector to ignore normal speech
        for (int i = 0; i < 2000; i++) v.feed(0.015);
        VadDetector.Event ev = VadDetector.Event.NONE;
        for (int i = 0; i < 5 && ev == VadDetector.Event.NONE; i++) ev = v.feed(0.06);
        assertEquals(VadDetector.Event.SPEECH_START, ev);
    }
}
