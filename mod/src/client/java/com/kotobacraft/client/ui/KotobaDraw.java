package com.kotobacraft.client.ui;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.core.config.KotobaConfig;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * Procedural pixel-art drawing in the vanilla Minecraft style: 9-slice beveled stone / parchment / container panels,
 * XP-bar style gauges, pixel stars, pitch-accent dot diagrams, waveform & F0 curves. Only uses {@code fill}/{@code text}
 * so it renders identically on 26.2 (blaze3d) and 26.3 (renderpearl) without touching render pipelines.
 */
public final class KotobaDraw {
    private KotobaDraw() {}

    /** Panel palette: border, body, light bevel, dark bevel, speckle A, speckle B, text. */
    public record Palette(int border, int body, int light, int dark, int speckA, int speckB, int text) {}

    public static final Palette STONE = new Palette(0xFF0B0B0B, 0xEC3B3B3E, 0xFF77777C, 0xFF1C1C1E, 0x30FFFFFF, 0x30000000, 0xFFFFFFFF);
    public static final Palette PARCHMENT = new Palette(0xFF4A3418, 0xFFE8D8AE, 0xFFFFF5D6, 0xFFB79A62, 0x40A07A3C, 0x30FFFFFF, 0xFF3B2A14);
    public static final Palette CONTAINER = new Palette(0xFF000000, 0xFFC6C6C6, 0xFFFFFFFF, 0xFF555555, 0x14000000, 0x22FFFFFF, 0xFF404040);
    public static final Palette DEEPSLATE = new Palette(0xFF050507, 0xF2242429, 0xFF4E4E58, 0xFF0E0E10, 0x22FFFFFF, 0x40000000, 0xFFE8E8E8);

    public static final int GOLD = 0xFFFFC72C;
    public static final int GOLD_DARK = 0xFFB8860B;
    public static final int RED = 0xFFE5392B;
    public static final int GREEN = 0xFF7CDB3A;
    public static final int CYAN = 0xFF55E6F0;
    public static final int GRAY = 0xFFA0A0A0;

    // ------------------------------------------------------------------ panels

    /** Beveled 9-slice panel with cut corners and deterministic speckle texture. */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, Palette p) {
        if (w < 6 || h < 6) return;
        g.fill(x + 1, y, x + w - 1, y + 1, p.border());
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, p.border());
        g.fill(x, y + 1, x + 1, y + h - 1, p.border());
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, p.border());
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, p.body());
        speckle(g, x + 3, y + 3, w - 6, h - 6, p.speckA(), p.speckB(), x * 31 + y * 17);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, p.light());
        g.fill(x + 1, y + 3, x + 3, y + h - 2, p.light());
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, p.dark());
        g.fill(x + w - 3, y + 2, x + w - 1, y + h - 3, p.dark());
        g.fill(x + 1, y + h - 3, x + 3, y + h - 1, mix(p.light(), p.dark()));
        g.fill(x + w - 3, y + 1, x + w - 1, y + 3, mix(p.light(), p.dark()));
    }

    /** Sunken (slot-like) inset box. */
    public static void inset(GuiGraphicsExtractor g, int x, int y, int w, int h, int body) {
        g.fill(x, y, x + w, y + h, body);
        g.fill(x, y, x + w - 1, y + 1, 0xFF373737);
        g.fill(x, y, x + 1, y + h - 1, 0xFF373737);
        g.fill(x + 1, y + h - 1, x + w, y + h, 0xFFFFFFFF & 0x80FFFFFF);
        g.fill(x + w - 1, y + 1, x + w, y + h, 0xFFFFFFFF & 0x80FFFFFF);
    }

    private static void speckle(GuiGraphicsExtractor g, int x, int y, int w, int h, int a, int b, int seed) {
        final int cell = 3;
        for (int cy = 0; cy + cell <= h; cy += cell) {
            for (int cx = 0; cx + cell <= w; cx += cell) {
                int hsh = hash(cx / cell + seed, cy / cell);
                int r = hsh & 15;
                if (r == 0) g.fill(x + cx, y + cy, x + cx + 2, y + cy + 1, a);
                else if (r == 1) g.fill(x + cx + 1, y + cy + 1, x + cx + 2, y + cy + 3, b);
            }
        }
    }

    /** Animated 2px gold frame for 言霊フィーバー. */
    public static void feverFrame(GuiGraphicsExtractor g, int x, int y, int w, int h, long timeMs, int level) {
        int base = level >= 3 ? 0xFFFF8C1A : GOLD;
        g.fill(x - 2, y - 2, x + w + 2, y, base);
        g.fill(x - 2, y + h, x + w + 2, y + h + 2, base);
        g.fill(x - 2, y, x, y + h, base);
        g.fill(x + w, y, x + w + 2, y + h, base);
        int perim = 2 * (w + h);
        int pos = (int) ((timeMs / 6) % perim);
        for (int k = 0; k < 3; k++) {
            int p = (pos + k * perim / 3) % perim;
            int sx, sy;
            if (p < w) { sx = x + p; sy = y - 2; }
            else if (p < w + h) { sx = x + w; sy = y + (p - w); }
            else if (p < 2 * w + h) { sx = x + w - (p - w - h); sy = y + h; }
            else { sx = x - 2; sy = y + h - (p - 2 * w - h); }
            g.fill(sx, sy, sx + 4, sy + 2, 0xFFFFFFE0);
        }
    }

    // ------------------------------------------------------------------ gauges / icons

    /** XP-bar style countdown gauge: green → yellow → red, pulsing when low. */
    public static void gauge(GuiGraphicsExtractor g, int x, int y, int w, int h, float frac, long timeMs) {
        g.fill(x, y, x + w, y + h, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF2B2B2B);
        int fw = Math.round((w - 2) * Math.max(0, Math.min(1, frac)));
        int c = frac > 0.5f ? lerp(0xFFF2D22E, GREEN, (frac - 0.5f) * 2) : lerp(RED, 0xFFF2D22E, frac * 2);
        if (frac < 0.25f) {
            float pulse = 0.65f + 0.35f * (float) Math.abs(Math.sin(timeMs / 120.0));
            c = scale(c, pulse);
        }
        if (fw > 0) {
            g.fill(x + 1, y + 1, x + 1 + fw, y + h - 1, c);
            g.fill(x + 1, y + 1, x + 1 + fw, y + 2, scale(c, 1.35f));
            g.fill(x + 1, y + h - 2, x + 1 + fw, y + h - 1, scale(c, 0.65f));
        }
        for (int nx = x + 1 + 10; nx < x + w - 1; nx += 10) g.fill(nx, y + 1, nx + 1, y + h - 1, 0x40000000);
    }

    private static final String[] STAR = {"..#..", ".###.", "#####", ".###.", ".#.#."};

    public static void star(GuiGraphicsExtractor g, int x, int y, int color) {
        for (int r = 0; r < 5; r++)
            for (int c = 0; c < 5; c++)
                if (STAR[r].charAt(c) == '#') g.fill(x + c, y + r, x + c + 1, y + r + 1, color);
    }

    /** Five mastery stars (Lv.0–5). Returns width. */
    public static int stars(GuiGraphicsExtractor g, int x, int y, int level) {
        for (int i = 0; i < 5; i++) {
            star(g, x + i * 6 + 1, y + 1, 0xFF1A1A1A);
            star(g, x + i * 6, y, i < level ? GOLD : 0xFF5A5A5A);
        }
        return 30;
    }

    public static void badge(GuiGraphicsExtractor g, Font f, String text, int x, int y, int bg, int fg) {
        int w = f.width(text) + 6;
        g.fill(x, y, x + w, y + 11, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + 10, bg);
        g.fill(x + 1, y + 1, x + w - 1, y + 2, scale(bg, 1.3f));
        g.text(f, text, x + 3, y + 2, fg, false);
    }

    // ------------------------------------------------------------------ text

    /** {@code kotobacraft:jp} – bundled Noto Sans JP (TTF) with the vanilla glyphs as fallback. */
    public static final FontDescription JP_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("kotobacraft", "jp"));

    public static boolean jpFontEnabled() {
        KotobaConfig cfg = KotobaCraft.config();
        return cfg == null || cfg.jpFont;
    }

    /** Japanese text as a component in the readable JP font (plain literal when {@code jpFont} is off). */
    public static MutableComponent jp(String s) {
        MutableComponent c = Component.literal(s == null ? "" : s);
        return jpFontEnabled() ? c.withStyle(st -> st.withFont(JP_FONT)) : c;
    }

    public static void scaledText(GuiGraphicsExtractor g, Font f, String s, float x, float y, float scale, int color, boolean shadow) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.text(f, s, 0, 0, color, shadow);
        g.pose().popMatrix();
    }

    public static void scaledText(GuiGraphicsExtractor g, Font f, Component s, float x, float y, float scale, int color, boolean shadow) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.text(f, s, 0, 0, color, shadow);
        g.pose().popMatrix();
    }

    /**
     * Headline centred at {@code cx} with optional ruby (furigana / IPA) above it, both in the JP font. Widths are
     * measured on the same styled components so centring matches what is drawn. Returns total height.
     */
    public static int ruby(GuiGraphicsExtractor g, Font f, String headline, String ruby, int cx, int y, float scale, int color, int rubyColor, boolean shadow) {
        int top = y;
        if (ruby != null && !ruby.isBlank()) {
            Component rc = jp(ruby);
            float rs = Math.max(0.5f, scale * 0.5f);
            float rw = f.width(rc) * rs;
            scaledText(g, f, rc, cx - rw / 2f, y, rs, rubyColor, shadow);
            y += Math.round(f.lineHeight * rs) + 1;
        }
        Component hc = jp(headline);
        float hw = f.width(hc) * scale;
        scaledText(g, f, hc, cx - hw / 2f, y, scale, color, shadow);
        return y - top + Math.round(f.lineHeight * scale);
    }

    // ------------------------------------------------------------------ pitch accent

    /**
     * Pitch accent L/H dot-and-drop diagram: a dot per mora (high or low row), connecting line, a red "┐" after the
     * accent kernel, mora labels underneath. {@code measured} (optional) overlays the speaker's H/L as hollow cyan
     * squares. Returns width.
     */
    public static int pitchDiagram(GuiGraphicsExtractor g, Font f, int x, int y, List<String> morae, List<String> contour,
                                   List<String> measured, int cell, int lineColor, int labelColor) {
        int n = Math.min(morae.size(), contour.size());
        if (n == 0) return 0;
        int hiY = y + 2;
        int loY = y + 10;
        int px = -1, py = -1;
        int drop = -1;
        for (int i = 0; i + 1 < n; i++) if ("H".equals(contour.get(i)) && "L".equals(contour.get(i + 1))) { drop = i; break; }
        for (int i = 0; i < n; i++) {
            int cx = x + i * cell + cell / 2;
            int cy = "H".equals(contour.get(i)) ? hiY : loY;
            if (px >= 0) line(g, px, py, cx, cy, lineColor);
            px = cx;
            py = cy;
        }
        if (drop >= 0) {
            int bx = x + (drop + 1) * cell;
            g.fill(bx - cell / 2, hiY - 4, bx + 1, hiY - 3, RED);
            g.fill(bx, hiY - 4, bx + 1, loY + 2, RED);
        }
        for (int i = 0; i < n; i++) {
            int cx = x + i * cell + cell / 2;
            boolean high = "H".equals(contour.get(i));
            int cy = high ? hiY : loY;
            g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFF000000);
            g.fill(cx - 1, cy - 1, cx + 2, cy + 2, high ? GOLD : 0xFFE0E0E0);
            if (measured != null && i < measured.size() && !measured.get(i).isEmpty()) {
                int my = "H".equals(measured.get(i)) ? hiY : loY;
                boolean ok = measured.get(i).equals(contour.get(i));
                int mc = ok ? CYAN : RED;
                g.fill(cx - 3, my - 3, cx + 4, my - 2, mc);
                g.fill(cx - 3, my + 3, cx + 4, my + 4, mc);
                g.fill(cx - 3, my - 3, cx - 2, my + 4, mc);
                g.fill(cx + 3, my - 3, cx + 4, my + 4, mc);
            }
            Component m = jp(morae.get(i));
            g.text(f, m, cx - f.width(m) / 2, loY + 6, labelColor, false);
        }
        return n * cell;
    }

    /** 1px pixel line (Bresenham). */
    public static void line(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
        int dx = Math.abs(x1 - x0), sx = x0 < x1 ? 1 : -1;
        int dy = -Math.abs(y1 - y0), sy = y0 < y1 ? 1 : -1;
        int err = dx + dy;
        int guard = 0;
        while (guard++ < 2048) {
            g.fill(x0, y0, x0 + 1, y0 + 1, color);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += sx; }
            if (e2 <= dx) { err += dx; y0 += sy; }
        }
    }

    // ------------------------------------------------------------------ oscilloscope

    /** Mirrored level bars (live microphone waveform). */
    public static void waveform(GuiGraphicsExtractor g, int x, int y, int w, int h, float[] levels, int color) {
        if (levels == null || levels.length == 0) return;
        int mid = y + h / 2;
        int bars = Math.max(1, w / 2);
        for (int i = 0; i < bars; i++) {
            int idx = levels.length - bars + i;
            float v = idx >= 0 ? levels[idx] : 0f;
            int a = Math.max(0, Math.min(h / 2 - 1, Math.round(v * (h / 2f))));
            int bx = x + i * 2;
            g.fill(bx, mid - a, bx + 1, mid + a + 1, color);
        }
    }

    /** Expected L/H contour as a faint step line across the box (target accent). */
    public static void contourGuide(GuiGraphicsExtractor g, int x, int y, int w, int h, List<String> contour, int color) {
        int n = contour.size();
        if (n == 0) return;
        int hi = y + h / 4, lo = y + 3 * h / 4;
        int prevY = -1;
        for (int i = 0; i < n; i++) {
            int x0 = x + i * w / n, x1 = x + (i + 1) * w / n;
            int yy = "H".equals(contour.get(i)) ? hi : lo;
            g.fill(x0, yy, x1, yy + 1, color);
            if (prevY >= 0 && prevY != yy) g.fill(x0, Math.min(prevY, yy), x0 + 1, Math.max(prevY, yy) + 1, color);
            prevY = yy;
        }
    }

    /** Plots semitone values (NaN = gap) across the box; ±range semitones fill the height. */
    public static void curve(GuiGraphicsExtractor g, int x, int y, int w, int h, double[] st, double range, int color) {
        if (st == null || st.length == 0) return;
        int mid = y + h / 2;
        int px = Integer.MIN_VALUE, py = 0;
        for (int i = 0; i < st.length; i++) {
            if (Double.isNaN(st[i])) { px = Integer.MIN_VALUE; continue; }
            int cx = x + (st.length == 1 ? w / 2 : i * (w - 1) / (st.length - 1));
            int cy = mid - (int) Math.round(Math.max(-range, Math.min(range, st[i])) / range * (h / 2.0 - 1));
            if (px != Integer.MIN_VALUE) line(g, px, py, cx, cy, color);
            else g.fill(cx, cy, cx + 1, cy + 1, color);
            px = cx;
            py = cy;
        }
    }

    /** Live F0 (Hz, 0 = unvoiced) → semitones relative to the voiced median of the window. */
    public static double[] hzToSemitones(float[] hz) {
        double[] out = new double[hz.length];
        double[] voiced = new double[hz.length];
        int n = 0;
        for (float f : hz) if (f > 0) voiced[n++] = f;
        if (n == 0) {
            java.util.Arrays.fill(out, Double.NaN);
            return out;
        }
        double[] sorted = java.util.Arrays.copyOf(voiced, n);
        java.util.Arrays.sort(sorted);
        double med = sorted[n / 2];
        for (int i = 0; i < hz.length; i++) out[i] = hz[i] > 0 ? 12 * Math.log(hz[i] / med) / Math.log(2) : Double.NaN;
        return out;
    }

    // ------------------------------------------------------------------ colour utils

    static int hash(int a, int b) {
        int h = a * 0x27d4eb2d ^ b * 0x165667b1;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        return h;
    }

    public static int lerp(int c0, int c1, float t) {
        t = Math.max(0, Math.min(1, t));
        int a = (int) (((c0 >>> 24) & 255) * (1 - t) + ((c1 >>> 24) & 255) * t);
        int r = (int) (((c0 >> 16) & 255) * (1 - t) + ((c1 >> 16) & 255) * t);
        int gg = (int) (((c0 >> 8) & 255) * (1 - t) + ((c1 >> 8) & 255) * t);
        int b = (int) ((c0 & 255) * (1 - t) + (c1 & 255) * t);
        return a << 24 | r << 16 | gg << 8 | b;
    }

    public static int mix(int a, int b) {
        return lerp(a, b, 0.5f);
    }

    public static int scale(int c, float f) {
        int r = Math.min(255, (int) (((c >> 16) & 255) * f));
        int gg = Math.min(255, (int) (((c >> 8) & 255) * f));
        int b = Math.min(255, (int) ((c & 255) * f));
        return (c & 0xFF000000) | r << 16 | gg << 8 | b;
    }

    public static int withAlpha(int c, int alpha) {
        return (alpha & 255) << 24 | (c & 0xFFFFFF);
    }
}
