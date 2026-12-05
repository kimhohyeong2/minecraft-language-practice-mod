package com.kotobacraft.audio;

/**
 * Simple RMS voice-activity detector with an adaptive noise floor.
 * Feed one frame RMS (0..1) at a time; it reports speech start/end transitions.
 */
public final class VadDetector {
    public enum Event { NONE, SPEECH_START, SPEECH_END, TOO_SHORT }

    private final double baseThreshold;
    private final int startFrames;
    private final int hangoverFrames;
    private final int maxFrames;
    private final int minSpeechFrames;

    private double noiseFloor = 0.005;
    private boolean inSpeech;
    private int above;
    private int silent;
    private int speechFrames;

    /**
     * @param frameMs duration of each fed frame
     */
    public VadDetector(double threshold, int frameMs) {
        this(threshold, Math.max(1, 60 / frameMs), Math.max(1, 650 / frameMs), Math.max(1, 7000 / frameMs), Math.max(1, 200 / frameMs));
    }

    public VadDetector(double threshold, int startFrames, int hangoverFrames, int maxFrames, int minSpeechFrames) {
        this.baseThreshold = threshold;
        this.startFrames = startFrames;
        this.hangoverFrames = hangoverFrames;
        this.maxFrames = maxFrames;
        this.minSpeechFrames = minSpeechFrames;
    }

    /** Starts from the measured room noise instead of assuming a silent room. */
    public void seedNoiseFloor(double rms) {
        if (rms > 0 && Double.isFinite(rms)) noiseFloor = Math.min(rms, MAX_NOISE);
    }

    /** Never demand more than this: normal speech into a laptop/headset mic is well above it. */
    static final double MAX_THRESHOLD = 0.04;
    /** Noise floor can't climb past this, otherwise quiet speech would slowly be learned as "noise". */
    static final double MAX_NOISE = MAX_THRESHOLD / 3.0;

    /**
     * Relative to the room: 3.5x the noise floor, never below 0.004 (a quiet laptop mic idles near 0.0007 and soft
     * speech on it can stay under 0.015), never above {@link #MAX_THRESHOLD}. The configured value is only a cap
     * on the low end when it is lower than the relative one.
     */
    private double sensitivity = 1.0;

    /** >1 = more sensitive (lower threshold). */
    public void setSensitivity(double s) {
        if (s > 0 && Double.isFinite(s)) sensitivity = s;
    }

    public double threshold() {
        return rawThreshold() / sensitivity;
    }

    private double rawThreshold() {
        double relative = Math.max(MIN_THRESHOLD, noiseFloor * 3.5);
        return Math.min(Math.max(relative, Math.min(baseThreshold, MIN_THRESHOLD)), MAX_THRESHOLD);
    }

    static final double MIN_THRESHOLD = 0.004;

    public boolean inSpeech() {
        return inSpeech;
    }

    public Event feed(double rms) {
        double th = threshold();
        if (!inSpeech) {
            if (rms >= th) {
                if (++above >= startFrames) {
                    inSpeech = true;
                    silent = 0;
                    speechFrames = above;
                    above = 0;
                    return Event.SPEECH_START;
                }
            } else {
                above = 0;
                // Learn only from clearly quiet frames, slowly, and never past MAX_NOISE.
                if (rms < th * 0.5) noiseFloor = Math.min(MAX_NOISE, noiseFloor * 0.98 + rms * 0.02);
            }
            return Event.NONE;
        }
        speechFrames++;
        if (rms < th * 0.6) silent++;
        else silent = 0;
        if (silent >= hangoverFrames || speechFrames >= maxFrames) {
            inSpeech = false;
            int voiced = speechFrames - silent;
            silent = 0;
            speechFrames = 0;
            return voiced >= minSpeechFrames ? Event.SPEECH_END : Event.TOO_SHORT;
        }
        return Event.NONE;
    }

    public void reset() {
        inSpeech = false;
        above = 0;
        silent = 0;
        speechFrames = 0;
    }

    public static double rms(short[] s, int off, int len) {
        if (len <= 0) return 0;
        double acc = 0;
        for (int i = off; i < off + len; i++) {
            double v = s[i] / 32768.0;
            acc += v * v;
        }
        return Math.sqrt(acc / len);
    }
}
