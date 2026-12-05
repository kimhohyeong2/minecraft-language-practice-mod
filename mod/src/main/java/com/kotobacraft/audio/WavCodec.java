package com.kotobacraft.audio;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Base64;

/** Minimal RIFF/WAVE PCM16 encoder/decoder. */
public final class WavCodec {
    private WavCodec() {}

    public record Pcm(short[] samples, int sampleRate, int channels) {}

    /** Wraps little-endian signed 16-bit PCM bytes into a WAV container. */
    public static byte[] encodePcm16(byte[] pcm, int sampleRate, int channels) {
        int dataLen = pcm.length - (pcm.length % 2);
        ByteBuffer b = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + dataLen).put(new byte[]{'W', 'A', 'V', 'E'});
        b.put(new byte[]{'f', 'm', 't', ' '}).putInt(16).putShort((short) 1).putShort((short) channels)
                .putInt(sampleRate).putInt(sampleRate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16);
        b.put(new byte[]{'d', 'a', 't', 'a'}).putInt(dataLen).put(pcm, 0, dataLen);
        return b.array();
    }

    public static String encodeBase64Wav(byte[] pcm, int sampleRate) {
        return Base64.getEncoder().encodeToString(encodePcm16(pcm, sampleRate, 1));
    }

    /** Parses a PCM16 WAV (skips unknown chunks). Multi-channel input is down-mixed to mono. */
    public static Pcm decode(byte[] wav) {
        ByteBuffer b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        if (wav.length < 12 || b.getInt(0) != 0x46464952 || b.getInt(8) != 0x45564157) {
            throw new IllegalArgumentException("not a RIFF/WAVE file");
        }
        int pos = 12;
        int channels = 1, rate = 16000, bits = 16;
        while (pos + 8 <= wav.length) {
            int id = b.getInt(pos);
            int len = b.getInt(pos + 4);
            int body = pos + 8;
            if (id == 0x20746d66) { // "fmt "
                int fmt = b.getShort(body) & 0xffff;
                channels = b.getShort(body + 2);
                rate = b.getInt(body + 4);
                bits = b.getShort(body + 14);
                if (fmt != 1 && fmt != 0xFFFE) throw new IllegalArgumentException("unsupported WAV format " + fmt);
            } else if (id == 0x61746164) { // "data"
                if (bits != 16) throw new IllegalArgumentException("only 16-bit WAV supported");
                int n = Math.min(len, wav.length - body) / 2 / Math.max(1, channels);
                short[] out = new short[n];
                for (int i = 0; i < n; i++) {
                    int acc = 0;
                    for (int c = 0; c < channels; c++) acc += b.getShort(body + (i * channels + c) * 2);
                    out[i] = (short) (acc / channels);
                }
                return new Pcm(out, rate, 1);
            }
            pos = body + len + (len & 1);
        }
        throw new IllegalArgumentException("no data chunk");
    }

    public static short[] toShorts(byte[] pcmLe, int len) {
        short[] s = new short[len / 2];
        for (int i = 0; i < s.length; i++) s[i] = (short) ((pcmLe[2 * i] & 0xff) | (pcmLe[2 * i + 1] << 8));
        return s;
    }

    public static byte[] toBytes(short[] s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length * 2);
        for (short v : s) {
            out.write(v & 0xff);
            out.write((v >> 8) & 0xff);
        }
        return out.toByteArray();
    }
}
