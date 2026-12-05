package com.kotobacraft.audio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lightweight F0 tracker (normalized autocorrelation) used for the live pitch overlay and the offline mock scorer.
 * The authoritative pitch-accent scoring is done by the sidecar (pyworld/parselmouth); this is a visual aid.
 */
public final class PitchTracker {
    public static final float MIN_HZ = 70f;
    public static final float MAX_HZ = 450f;

    private PitchTracker() {}

    /** Returns F0 in Hz for the window, or 0 when unvoiced/silent. */
    public static float estimateF0(short[] s, int off, int len, int sampleRate) {
        if (len < 64) return 0f;
        double mean = 0;
        for (int i = off; i < off + len; i++) mean += s[i];
        mean /= len;
        double energy = 0;
        double[] x = new double[len];
        for (int i = 0; i < len; i++) {
            x[i] = s[off + i] - mean;
            energy += x[i] * x[i];
        }
        double rms = Math.sqrt(energy / len) / 32768.0;
        if (rms < 0.008) return 0f;

        int minLag = Math.max(2, (int) (sampleRate / MAX_HZ));
        int maxLag = Math.min(len - 2, (int) (sampleRate / MIN_HZ));
        if (maxLag <= minLag) return 0f;
        double[] r = new double[maxLag + 2];
        double best = 0;
        for (int lag = minLag; lag <= maxLag + 1 && lag < len; lag++) {
            double num = 0, e1 = 0, e2 = 0;
            for (int i = 0; i + lag < len; i++) {
                num += x[i] * x[i + lag];
                e1 += x[i] * x[i];
                e2 += x[i + lag] * x[i + lag];
            }
            double v = (e1 > 0 && e2 > 0) ? num / Math.sqrt(e1 * e2) : 0;
            r[lag] = v;
            if (lag <= maxLag && v > best) best = v;
        }
        if (best < 0.5) return 0f;
        // Prefer the first strong local peak (avoids octave-down errors).
        int bestLag = -1;
        for (int lag = minLag + 1; lag < maxLag; lag++) {
            if (r[lag] >= 0.9 * best && r[lag] >= r[lag - 1] && r[lag] >= r[lag + 1]) {
                bestLag = lag;
                break;
            }
        }
        if (bestLag < 0) return 0f;
        double a = r[bestLag - 1], b = r[bestLag], c = r[bestLag + 1];
        double denom = a - 2 * b + c;
        double shift = denom == 0 ? 0 : 0.5 * (a - c) / denom;
        return (float) (sampleRate / (bestLag + shift));
    }

    /** F0 track with the given window/hop (ms). Unvoiced frames are 0. */
    public static float[] track(short[] pcm, int sampleRate, int windowMs, int hopMs) {
        int win = sampleRate * windowMs / 1000;
        int hop = Math.max(1, sampleRate * hopMs / 1000);
        if (pcm.length < win) return new float[0];
        int n = 1 + (pcm.length - win) / hop;
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = estimateF0(pcm, i * hop, win, sampleRate);
        return out;
    }

    public static int voicedCount(float[] hz) {
        int n = 0;
        for (float f : hz) if (f > 0) n++;
        return n;
    }

    /** Semitones relative to the speaker's median voiced F0; unvoiced frames are dropped. */
    public static double[] voicedSemitones(float[] hz) {
        double[] voiced = new double[voicedCount(hz)];
        int k = 0;
        for (float f : hz) if (f > 0) voiced[k++] = f;
        if (voiced.length == 0) return voiced;
        double[] sorted = voiced.clone();
        Arrays.sort(sorted);
        double median = sorted[sorted.length / 2];
        for (int i = 0; i < voiced.length; i++) voiced[i] = 12.0 * Math.log(voiced[i] / median) / Math.log(2);
        return voiced;
    }

    /** Linear resample to {@code n} points (the contract uses a 24-point normalized curve). */
    public static double[] resample(double[] curve, int n) {
        double[] out = new double[n];
        if (curve.length == 0 || n <= 0) return out;
        if (curve.length == 1) {
            Arrays.fill(out, curve[0]);
            return out;
        }
        for (int i = 0; i < n; i++) {
            double pos = (n == 1) ? 0 : i * (curve.length - 1.0) / (n - 1.0);
            int lo = (int) Math.floor(pos);
            int hi = Math.min(curve.length - 1, lo + 1);
            double t = pos - lo;
            out[i] = curve[lo] * (1 - t) + curve[hi] * t;
        }
        return out;
    }

    /** Mean semitone per mora, splitting the voiced curve into equal segments. */
    public static double[] segmentMeans(double[] semitones, int segments) {
        double[] out = new double[Math.max(0, segments)];
        if (segments <= 0 || semitones.length == 0) return out;
        for (int s = 0; s < segments; s++) {
            int a = (int) Math.floor(s * (double) semitones.length / segments);
            int b = Math.max(a + 1, (int) Math.floor((s + 1) * (double) semitones.length / segments));
            double acc = 0;
            int n = 0;
            for (int i = a; i < Math.min(b, semitones.length); i++) {
                acc += semitones[i];
                n++;
            }
            out[s] = n == 0 ? (s > 0 ? out[s - 1] : 0) : acc / n;
        }
        return out;
    }

    /** L/H label per segment relative to the midpoint of the segment range. */
    public static List<String> labels(double[] segmentMeans) {
        List<String> out = new ArrayList<>();
        if (segmentMeans.length == 0) return out;
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (double v : segmentMeans) {
            lo = Math.min(lo, v);
            hi = Math.max(hi, v);
        }
        double mid = (lo + hi) / 2;
        for (double v : segmentMeans) out.add(hi - lo < 1.0 ? "H" : (v >= mid ? "H" : "L"));
        return out;
    }

    /**
     * Direction agreement between the measured curve and an expected L/H contour: for each adjacent mora pair the
     * expected step (rise / fall / level) is compared with the measured semitone step. Returns 0..1.
     */
    public static double contourScore(double[] semitones, List<String> expected) {
        if (expected == null || expected.size() < 2) return semitones.length > 0 ? 1.0 : 0.0;
        if (semitones.length < expected.size()) return 0.0;
        double[] m = segmentMeans(semitones, expected.size());
        int ok = 0;
        for (int i = 0; i + 1 < expected.size(); i++) {
            int want = Integer.compare(level(expected.get(i + 1)), level(expected.get(i)));
            double diff = m[i + 1] - m[i];
            boolean good = switch (want) {
                case 1 -> diff > 0.5;
                case -1 -> diff < -0.5;
                default -> Math.abs(diff) < 1.5;
            };
            if (good) ok++;
        }
        return ok / (double) (expected.size() - 1);
    }

    private static int level(String s) {
        return "H".equalsIgnoreCase(s) ? 1 : 0;
    }
}
