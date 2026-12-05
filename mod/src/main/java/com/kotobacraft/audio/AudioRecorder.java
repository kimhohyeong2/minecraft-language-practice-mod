package com.kotobacraft.audio;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import java.io.ByteArrayOutputStream;
import java.util.function.Consumer;

/**
 * Microphone capture with standard Java Sound ({@code javax.sound.sampled}) – independent of GLFW/SDL, so it works the
 * same on Minecraft 26.2 (LWJGL GLFW) and 26.3 (SDL). 16 kHz mono 16-bit PCM, 400 ms pre-roll ring buffer, RMS VAD
 * or manual push-to-talk. Also exposes rolling level / F0 buffers for the live waveform & pitch overlay.
 */
public final class AudioRecorder implements AutoCloseable {
    public static final int SAMPLE_RATE = 16_000;
    public static final AudioFormat FORMAT = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
    public static final int FRAME_MS = 20;
    public static final int FRAME_BYTES = SAMPLE_RATE * 2 * FRAME_MS / 1000; // 640
    public static final int PREROLL_MS = 400;
    public static final int HISTORY = 160; // 3.2 s of 20 ms frames
    private static final int MAX_CAPTURE_BYTES = SAMPLE_RATE * 2 * 10; // 10 s

    public enum Mode { IDLE, VAD, MANUAL }

    private final PcmRingBuffer preroll = PcmRingBuffer.forMillis(PREROLL_MS, SAMPLE_RATE);
    /** Last 4 s of mic audio for the fallback "let the engine decide" submit when VAD never fires. */
    private final PcmRingBuffer recent = PcmRingBuffer.forMillis(4000, SAMPLE_RATE);
    /** Loudest frame since VAD was armed (fallback decision + diagnostics). */
    private volatile double peakSinceArm;
    private volatile long armedAtMs;
    private volatile long lastLevelLogMs;
    private final float[] levels = new float[HISTORY];
    private final float[] pitch = new float[HISTORY];
    private int histPos;

    private volatile TargetDataLine line;
    private volatile Thread thread;
    private volatile boolean running;
    private volatile Mode mode = Mode.IDLE;
    private volatile Consumer<byte[]> listener;
    private volatile boolean capturing;
    private volatile String lastError = "";
    private VadDetector vad;
    private final ByteArrayOutputStream capture = new ByteArrayOutputStream();
    private short[] prevFrame = new short[0];
    /** Frames before this time are ignored (our own cue sounds / TTS coming out of the speakers). */
    private volatile long ignoreUntilMs;
    /** Recent frame loudness (3 s) used to estimate the room noise; speech is ignored by taking a low percentile. */
    private final double[] recentRms = new double[150];
    private int recentPos;
    private int recentCount;

    /** Room noise = 20th percentile of the last 3 s, so talking (or game sounds peaking) can't raise it. */
    public double ambientRms() {
        double[] copy;
        synchronized (recentRms) {
            if (recentCount < 10) return 0.005;
            copy = java.util.Arrays.copyOf(recentRms, recentCount);
        }
        java.util.Arrays.sort(copy);
        return copy[(int) (copy.length * 0.2)];
    }

    /** Don't treat anything heard for the next {@code ms} as speech (and keep it out of the pre-roll). */
    public void suppressFor(long ms) {
        long until = System.currentTimeMillis() + Math.max(0, ms);
        if (until > ignoreUntilMs) ignoreUntilMs = until;
    }

    public boolean isOpen() { return running && line != null; }
    public boolean isCapturing() { return capturing; }
    public Mode mode() { return mode; }
    public String lastError() { return lastError; }

    private volatile String device = "";
    private volatile double sensitivity = 1.0;

    /** Names of the inputs that can record 16 kHz mono (for the settings screen). */
    public static java.util.List<String> captureDevices() {
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, FORMAT);
        java.util.List<String> out = new java.util.ArrayList<>();
        for (javax.sound.sampled.Mixer.Info mi : AudioSystem.getMixerInfo()) {
            try {
                if (AudioSystem.getMixer(mi).isLineSupported(info) && !out.contains(mi.getName())) out.add(mi.getName());
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /** Picks the input device ("" = system default) and sensitivity; reopens the mic if the device changed. */
    public void configure(String deviceName, double micSensitivity) {
        sensitivity = micSensitivity;
        String d = deviceName == null ? "" : deviceName;
        if (!d.equals(device)) {
            device = d;
            boolean wasOpen = isOpen();
            close();
            if (wasOpen) open();
        }
    }

    /** Current speech-detection threshold (for the live meter). */
    public double currentThreshold() {
        VadDetector v = vad;
        if (v != null && mode == Mode.VAD) return v.threshold();
        VadDetector probe = new VadDetector(0.006, FRAME_MS);
        probe.seedNoiseFloor(ambientRms());
        probe.setSensitivity(sensitivity);
        return probe.threshold();
    }

    /** Latest frame loudness 0..1 (same scale as the threshold). */
    public double currentLevel() {
        synchronized (recentRms) {
            if (recentCount == 0) return 0;
            return recentRms[(recentPos - 1 + recentRms.length) % recentRms.length];
        }
    }

    /** Opens the chosen (or default) microphone. Returns false (and sets {@link #lastError()}) when unavailable. */
    public synchronized boolean open() {
        if (isOpen()) return true;
        try {
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, FORMAT);
            TargetDataLine l = null;
            if (!device.isEmpty()) {
                for (javax.sound.sampled.Mixer.Info mi : AudioSystem.getMixerInfo()) {
                    if (mi.getName().equals(device) && AudioSystem.getMixer(mi).isLineSupported(info)) {
                        l = (TargetDataLine) AudioSystem.getMixer(mi).getLine(info);
                        break;
                    }
                }
            }
            if (l == null) {
                if (!AudioSystem.isLineSupported(info)) {
                    lastError = "no microphone supporting 16 kHz mono PCM";
                    return false;
                }
                l = (TargetDataLine) AudioSystem.getLine(info);
            }
            l.open(FORMAT, FRAME_BYTES * 8);
            l.start();
            line = l;
            running = true;
            preroll.clear();
            Thread t = new Thread(this::loop, "KotobaCraft-Mic");
            t.setDaemon(true);
            thread = t;
            t.start();
            lastError = "";
            com.kotobacraft.KotobaCraft.LOGGER.info("[KotobaCraft] microphone opened: {}", device.isEmpty() ? "system default" : device);
            return true;
        } catch (LineUnavailableException | SecurityException | IllegalArgumentException e) {
            lastError = "microphone unavailable: " + e.getMessage();
            return false;
        }
    }

    /** Arms voice-activity detection: the next detected utterance (with pre-roll) is delivered to {@code onUtterance}. */
    public synchronized void armVad(double threshold, Consumer<byte[]> onUtterance) {
        vad = new VadDetector(threshold, FRAME_MS);
        vad.seedNoiseFloor(ambientRms());
        vad.setSensitivity(sensitivity);
        peakSinceArm = 0;
        armedAtMs = System.currentTimeMillis();
        recent.clear();
        com.kotobacraft.KotobaCraft.LOGGER.info("[KotobaCraft] listening: noise={} threshold={}",
                String.format("%.4f", ambientRms()), String.format("%.4f", vad.threshold()));
        listener = onUtterance;
        resetCapture();
        mode = Mode.VAD;
    }

    /** Push-to-talk press: starts capturing immediately, including the 400 ms pre-roll. */
    public synchronized void beginManual(Consumer<byte[]> onUtterance) {
        listener = onUtterance;
        resetCapture();
        byte[] pre = preroll.snapshot();
        capture.write(pre, 0, pre.length);
        capturing = true;
        mode = Mode.MANUAL;
    }

    /** Push-to-talk release: delivers the captured audio. */
    public synchronized void endManual() {
        if (mode != Mode.MANUAL) return;
        deliver();
        mode = Mode.IDLE;
    }

    public double peakSinceArm() { return peakSinceArm; }
    public long armedAtMs() { return armedAtMs; }

    /**
     * Fallback when VAD didn't trigger: hand over the last 4 s if anything clearly louder than the room was heard.
     * Returns null when there is nothing worth sending (or VAD is mid-utterance).
     */
    public synchronized byte[] takeRecentIfVoiced() {
        if (mode != Mode.VAD || capturing) return null;
        double noise = ambientRms();
        if (peakSinceArm < Math.max(0.002, noise * 2.5)) return null;
        byte[] data = recent.snapshot();
        Consumer<byte[]> l = listener;
        mode = Mode.IDLE;
        listener = null;
        recent.clear();
        com.kotobacraft.KotobaCraft.LOGGER.info("[KotobaCraft] VAD missed it (peak={} threshold={}): sending last {} ms to the engine",
                String.format("%.4f", peakSinceArm), String.format("%.4f", vad == null ? 0 : vad.threshold()), data.length * 1000L / (SAMPLE_RATE * 2));
        if (l != null && data.length > 0) l.accept(data);
        return data;
    }

    public synchronized void disarm() {
        mode = Mode.IDLE;
        listener = null;
        resetCapture();
    }

    private void resetCapture() {
        capture.reset();
        capturing = false;
    }

    private void deliver() {
        byte[] data = capture.toByteArray();
        Consumer<byte[]> l = listener;
        resetCapture();
        listener = null;
        if (l != null && data.length > 0) l.accept(data);
    }

    private void loop() {
        byte[] buf = new byte[FRAME_BYTES];
        while (running) {
            TargetDataLine l = line;
            if (l == null) break;
            int n = 0;
            while (n < buf.length && running) {
                int r = l.read(buf, n, buf.length - n);
                if (r <= 0) break;
                n += r;
            }
            if (n < buf.length) continue;
            onFrame(buf);
        }
    }

    private void onFrame(byte[] frame) {
        short[] s = WavCodec.toShorts(frame, frame.length);
        double rms = VadDetector.rms(s, 0, s.length);
        // 40 ms analysis window = previous frame + current frame
        short[] win = new short[prevFrame.length + s.length];
        System.arraycopy(prevFrame, 0, win, 0, prevFrame.length);
        System.arraycopy(s, 0, win, prevFrame.length, s.length);
        float f0 = PitchTracker.estimateF0(win, 0, win.length, SAMPLE_RATE);
        prevFrame = s;
        boolean ignored = System.currentTimeMillis() < ignoreUntilMs;
        if (!ignored) {
            synchronized (recentRms) {
                recentRms[recentPos] = rms;
                recentPos = (recentPos + 1) % recentRms.length;
                recentCount = Math.min(recentCount + 1, recentRms.length);
            }
        }
        synchronized (levels) {
            levels[histPos] = (float) Math.min(1.0, rms * 4.0);
            pitch[histPos] = f0;
            histPos = (histPos + 1) % HISTORY;
        }
        synchronized (this) {
            if (!ignored && mode == Mode.VAD) {
                recent.write(frame, 0, frame.length);
                if (rms > peakSinceArm) peakSinceArm = rms;
                long t = System.currentTimeMillis();
                if (t - lastLevelLogMs > 3000) {
                    lastLevelLogMs = t;
                    com.kotobacraft.KotobaCraft.LOGGER.info("[KotobaCraft] mic level: peak={} noise={} threshold={}",
                            String.format("%.4f", peakSinceArm), String.format("%.4f", ambientRms()), String.format("%.4f", vad.threshold()));
                }
            }
            if (ignored && mode == Mode.VAD && !capturing) {
                preroll.clear();
                return;
            }
            switch (mode) {
                case VAD -> {
                    VadDetector.Event ev = vad.feed(rms);
                    if (ev == VadDetector.Event.SPEECH_START) {
                        capture.reset();
                        byte[] pre = preroll.snapshot();
                        capture.write(pre, 0, pre.length);
                        capturing = true;
                    }
                    if (capturing) capture.write(frame, 0, frame.length);
                    if (ev == VadDetector.Event.SPEECH_END) {
                        mode = Mode.IDLE;
                        deliver();
                    } else if (ev == VadDetector.Event.TOO_SHORT) {
                        resetCapture();
                    }
                }
                case MANUAL -> {
                    capture.write(frame, 0, frame.length);
                    if (capture.size() >= MAX_CAPTURE_BYTES) {
                        mode = Mode.IDLE;
                        deliver();
                    }
                }
                default -> { }
            }
        }
        preroll.write(frame, 0, frame.length);
    }

    /** Oldest-to-newest normalized levels (0..1) for the waveform view. */
    public float[] levelHistory() {
        return snapshot(levels);
    }

    /** Oldest-to-newest F0 in Hz (0 = unvoiced) for the live pitch curve. */
    public float[] pitchHistory() {
        return snapshot(pitch);
    }

    private float[] snapshot(float[] src) {
        float[] out = new float[HISTORY];
        synchronized (levels) {
            for (int i = 0; i < HISTORY; i++) out[i] = src[(histPos + i) % HISTORY];
        }
        return out;
    }

    @Override
    public synchronized void close() {
        running = false;
        mode = Mode.IDLE;
        TargetDataLine l = line;
        line = null;
        if (l != null) {
            try {
                l.stop();
                l.close();
            } catch (Exception ignored) {
            }
        }
        thread = null;
        resetCapture();
    }
}
