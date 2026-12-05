package com.kotobacraft.audio;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.LineEvent;
import java.io.ByteArrayInputStream;
import java.util.Locale;

/** Plays sidecar TTS WAV bytes with Java Sound; falls back to macOS {@code say} when the sidecar is offline. */
public final class TtsPlayer {
    private TtsPlayer() {}

    public static void playWav(byte[] wav) {
        Thread t = new Thread(() -> {
            try (AudioInputStream in = AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))) {
                Clip clip = AudioSystem.getClip();
                clip.open(in);
                clip.addLineListener(ev -> {
                    if (ev.getType() == LineEvent.Type.STOP) clip.close();
                });
                clip.start();
            } catch (Exception e) {
                System.err.println("[KotobaCraft] TTS playback failed: " + e);
            }
        }, "KotobaCraft-TTS");
        t.setDaemon(true);
        t.start();
    }

    public static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    /** Offline fallback using the macOS system voice (Kyoko for Japanese, Samantha for English). */
    public static boolean sayFallback(String language, String text, int rate) {
        if (!isMac() || text == null || text.isBlank()) return false;
        String voice = "ja".equals(language) ? "Kyoko" : "Samantha";
        try {
            new ProcessBuilder("say", "-v", voice, "-r", Integer.toString(rate), text)
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
