package com.kotobacraft.audio;

/** Fixed-size byte ring buffer used as the 400 ms microphone pre-roll (prevents clipped initial consonants). */
public final class PcmRingBuffer {
    private final byte[] buf;
    private int writePos;
    private int size;

    public PcmRingBuffer(int capacityBytes) {
        this.buf = new byte[Math.max(2, capacityBytes)];
    }

    public static PcmRingBuffer forMillis(int ms, int sampleRate) {
        int bytes = sampleRate * 2 * ms / 1000;
        return new PcmRingBuffer(bytes - (bytes % 2));
    }

    public synchronized void write(byte[] data, int off, int len) {
        if (len >= buf.length) {
            System.arraycopy(data, off + len - buf.length, buf, 0, buf.length);
            writePos = 0;
            size = buf.length;
            return;
        }
        int first = Math.min(len, buf.length - writePos);
        System.arraycopy(data, off, buf, writePos, first);
        System.arraycopy(data, off + first, buf, 0, len - first);
        writePos = (writePos + len) % buf.length;
        size = Math.min(buf.length, size + len);
    }

    /** Oldest-to-newest copy of the buffered bytes. */
    public synchronized byte[] snapshot() {
        byte[] out = new byte[size];
        int start = (writePos - size + buf.length) % buf.length;
        int first = Math.min(size, buf.length - start);
        System.arraycopy(buf, start, out, 0, first);
        System.arraycopy(buf, 0, out, first, size - first);
        return out;
    }

    public synchronized int size() {
        return size;
    }

    public int capacity() {
        return buf.length;
    }

    public synchronized void clear() {
        size = 0;
        writePos = 0;
    }
}
