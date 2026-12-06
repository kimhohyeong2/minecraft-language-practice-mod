package com.kotobacraft.client.companion;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.client.ChallengeController;
import com.kotobacraft.client.ui.KotobaDraw;
import com.kotobacraft.client.voice.SpeechService;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Options.HudAnchor;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.srs.Tier;
import com.kotobacraft.network.KotobaPayloads;
import com.kotobacraft.server.companion.CompanionDialogues;
import com.kotobacraft.server.companion.CompanionDialogues.Dialogue;
import com.kotobacraft.server.companion.CompanionDialogues.Line;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;

/**
 * The companion's speech bubble (top-left, beside the challenge card): Japanese in the JP font with furigana over
 * kanji tokens (from the gloss), Korean underneath; fades out after ~6 s. Also shows the companion's reaction when a
 * companion reply challenge ends (pass → react_ok, miss → gentle model answer).
 */
public final class CompanionSpeechHud implements HudElement {
    private static final long SHOW_MS = 6_000L;
    private static final long FADE_MS = 800L;
    private static final int MAX_W = 190;
    private static final int PAD = 5;

    private record Speech(int entityId, String ja, String kana, String ko, List<LexiconEntry.Gloss> gloss, boolean question,
                          long shownAtMs) {}

    private static volatile Speech current;
    private static int lastEntityId = -1;
    private static long reactedId = Long.MIN_VALUE;

    /** S2C {@code CompanionSay}: show the bubble and (if auto-TTS is on) speak it. */
    public static void onSay(KotobaPayloads.CompanionSay p) {
        lastEntityId = p.entityId();
        show(p.entityId(), p.ja(), p.kana(), p.ko(), CompanionDialogues.parseGloss(p.glossJson()), true);
    }

    private static void show(int entityId, String ja, String kana, String ko, List<LexiconEntry.Gloss> gloss, boolean question) {
        current = new Speech(entityId, ja, kana, ko, gloss, question, System.currentTimeMillis());
        KotobaConfig cfg = KotobaCraft.config();
        if (cfg.autoPlayTts && ja != null && !ja.isBlank()) SpeechService.get().speak("ja", ja);
    }

    private static void show(Line l, boolean question) {
        show(lastEntityId, l.kanji, l.kana, l.ko, l.gloss == null ? List.of() : l.gloss, question);
    }

    /** Client tick: when a companion reply challenge ends, the companion reacts. */
    public static void tick() {
        ChallengeController.Active a = ChallengeController.current();
        if (a == null || a.end == null || a.id == reactedId || a.entry == null
                || !CompanionDialogues.CATEGORY.equals(a.entry.category)) return;
        reactedId = a.id;
        Dialogue d = CompanionDialogues.byLexiconId(a.entry.id);
        if (d == null) return;
        Tier t;
        try {
            t = Tier.valueOf(a.end.tier());
        } catch (IllegalArgumentException e) {
            return;
        }
        if (t.passed() && d.reactOk != null) show(d.reactOk, false);
        else if (t.failed()) show(CompanionDialogues.hint(d), false);
    }

    public static void reset() {
        current = null;
        reactedId = Long.MIN_VALUE;
    }

    /** The question stays up while its reply challenge is still running. */
    private static boolean waitingForReply(Speech s) {
        if (!s.question()) return false;
        ChallengeController.Active a = ChallengeController.current();
        return a != null && a.end == null && a.entry != null && CompanionDialogues.CATEGORY.equals(a.entry.category)
                && a.startMs >= s.shownAtMs() - 1_000;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
        Speech s = current;
        if (s == null) return;
        long now = System.currentTimeMillis();
        long age = now - s.shownAtMs();
        if (waitingForReply(s)) age = Math.min(age, SHOW_MS - FADE_MS);
        if (age > SHOW_MS) {
            if (current == s) current = null;
            return;
        }
        float alpha = age > SHOW_MS - FADE_MS ? (SHOW_MS - age) / (float) FADE_MS : 1f;
        if (alpha <= 0.05f) return;
        Minecraft mc = Minecraft.getInstance();
        KotobaConfig cfg = KotobaCraft.config();
        render(g, mc, mc.font, s, cfg, alpha);
    }

    private static void render(GuiGraphicsExtractor g, Minecraft mc, Font font, Speech s, KotobaConfig cfg, float alpha) {
        float scale = (float) cfg.hudScale;
        int sw = Math.round(g.guiWidth() / scale);
        int sh = Math.round(g.guiHeight() / scale);
        // Beside the challenge card: card at top-centre → bubble top-left; card in a corner → the other corner.
        int w = MAX_W;
        int x;
        int y = 4;
        if (cfg.hudAnchor == HudAnchor.TOP_LEFT) {
            x = sw - w - 4;
        } else if (cfg.hudAnchor == HudAnchor.TOP_RIGHT) {
            x = 4;
        } else {
            int room = sw / 2 - 120 - 8; // challenge card is 240 wide, centred
            if (room >= 130) {
                w = Math.min(MAX_W, room);
            } else {
                y = Math.max(4, sh / 2 - 70); // narrow screen: left side, below the card's area
            }
            x = 4;
        }
        int inner = w - PAD * 2;

        String name = speakerName(mc, s.entityId());
        List<Cell> cells = s.gloss().isEmpty() ? null : cells(font, s.ja(), s.gloss());
        List<List<Cell>> rows = cells == null ? null : wrapCells(cells, inner);
        boolean anyRuby = rows != null && rows.stream().flatMap(List::stream).anyMatch(c -> c.ruby != null);
        float rubyScale = 0.5f;
        int rubyH = anyRuby ? Math.round(font.lineHeight * rubyScale) + 1 : 0;
        int rowH = rubyH + font.lineHeight + 1;
        List<FormattedCharSequence> plainJa = rows != null ? List.of() : font.split(KotobaDraw.jp(s.ja()), inner);
        String reading = rows == null && s.kana() != null && !s.kana().isBlank() && hasKanji(s.ja()) ? s.kana() : null;
        List<FormattedCharSequence> readingLines = reading == null ? List.of()
                : font.split(KotobaDraw.jp(reading), Math.round(inner / 0.75f));
        float koScale = 0.85f;
        List<FormattedCharSequence> koLines = s.ko() == null || s.ko().isBlank() ? List.of()
                : font.split(Component.literal(s.ko()), Math.round(inner / koScale));

        int nameH = font.lineHeight + 2;
        int readingH = readingLines.size() * Math.round(font.lineHeight * 0.75f + 1);
        int jaH = rows != null ? rows.size() * rowH : plainJa.size() * (font.lineHeight + 1);
        int koH = koLines.size() * Math.round(font.lineHeight * koScale + 1);
        int h = PAD + nameH + readingH + jaH + 2 + koH + PAD - 1;

        int a = Math.round(alpha * 255);
        int bg = KotobaDraw.withAlpha(0xFF1C1C22, Math.round(alpha * 0xE0));
        int border = KotobaDraw.withAlpha(s.question() ? 0xFF7FD7FF : 0xFF9BE58B, a);
        int white = KotobaDraw.withAlpha(0xFFFFFFFF, a);
        int gray = KotobaDraw.withAlpha(0xFFBFC7D5, a);
        int rubyColor = KotobaDraw.withAlpha(0xFFFFE08A, a);

        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        // bubble body with a 1px border and a small tail pointing down-left (toward the companion)
        g.fill(x + 1, y, x + w - 1, y + h, bg);
        g.fill(x, y + 1, x + 1, y + h - 1, bg);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, bg);
        g.fill(x + 1, y, x + w - 1, y + 1, border);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, border);
        g.fill(x, y + 1, x + 1, y + h - 1, border);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, border);
        for (int i = 0; i < 4; i++) g.fill(x + 10, y + h + i, x + 10 + (4 - i) * 2, y + h + i + 1, border);

        int cy = y + PAD;
        g.text(font, KotobaDraw.jp(name), x + PAD, cy, border, true);
        if (s.question()) {
            String tip = "대답해 봐요!";
            g.text(font, tip, x + w - PAD - font.width(tip), cy, gray, true);
        }
        cy += nameH;
        for (FormattedCharSequence l : readingLines) {
            g.pose().pushMatrix();
            g.pose().translate(x + PAD, cy);
            g.pose().scale(0.75f, 0.75f);
            g.text(font, l, 0, 0, rubyColor, true);
            g.pose().popMatrix();
            cy += Math.round(font.lineHeight * 0.75f + 1);
        }
        if (rows != null) {
            for (List<Cell> row : rows) {
                float cx = x + PAD;
                for (Cell c : row) {
                    Component text = KotobaDraw.jp(c.text);
                    float tw = font.width(text);
                    float tx = cx + (c.width - tw) / 2f;
                    if (c.ruby != null) {
                        Component ruby = KotobaDraw.jp(c.ruby);
                        float preW = font.width(KotobaDraw.jp(c.rubyPre));
                        float baseW = font.width(KotobaDraw.jp(c.rubyBase));
                        float rw = font.width(ruby) * rubyScale;
                        float rx = Math.max(cx, Math.min(cx + c.width - rw, tx + preW + baseW / 2f - rw / 2f));
                        KotobaDraw.scaledText(g, font, ruby, rx, cy, rubyScale, rubyColor, true);
                    }
                    KotobaDraw.scaledText(g, font, text, tx, cy + rubyH, 1f, white, true);
                    cx += c.width;
                }
                cy += rowH;
            }
        } else {
            for (FormattedCharSequence l : plainJa) {
                g.text(font, l, x + PAD, cy, white, true);
                cy += font.lineHeight + 1;
            }
        }
        cy += 2;
        for (FormattedCharSequence l : koLines) {
            g.pose().pushMatrix();
            g.pose().translate(x + PAD, cy);
            g.pose().scale(koScale, koScale);
            g.text(font, l, 0, 0, gray, true);
            g.pose().popMatrix();
            cy += Math.round(font.lineHeight * koScale + 1);
        }
        g.pose().popMatrix();
    }

    private static String speakerName(Minecraft mc, int entityId) {
        if (mc.level != null && entityId >= 0) {
            Entity e = mc.level.getEntity(entityId);
            if (e != null) return e.getName().getString();
        }
        return "ユキ";
    }

    private static boolean hasKanji(String s) {
        return s != null && s.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN);
    }

    // ------------------------------------------------------------------ gloss cells (furigana over kanji)

    private record Cell(String text, String ruby, String rubyPre, String rubyBase, float width) {}

    private static List<Cell> cells(Font font, String sentence, List<LexiconEntry.Gloss> gloss) {
        List<LexiconEntry.Gloss> tokens = LexiconEntry.alignGloss(sentence, gloss);
        if (tokens == null) return null;
        List<Cell> out = new ArrayList<>();
        for (LexiconEntry.Gloss t : tokens) {
            String ruby = null, pre = "", base = t.t;
            if (t.hasKanji() && t.r != null && !t.r.isBlank() && !t.r.equals(t.t)) {
                // Strip okurigana shared by surface and reading so furigana sits over the kanji only.
                int a = 0, b = 0;
                while (a < t.t.length() && a < t.r.length() && t.t.charAt(a) == t.r.charAt(a)) a++;
                while (b < t.t.length() - a && b < t.r.length() - a
                        && t.t.charAt(t.t.length() - 1 - b) == t.r.charAt(t.r.length() - 1 - b)) b++;
                pre = t.t.substring(0, a);
                base = t.t.substring(a, t.t.length() - b);
                ruby = t.r.substring(a, t.r.length() - b);
                if (base.isEmpty() || ruby.isEmpty()) {
                    ruby = null;
                    pre = "";
                    base = t.t;
                }
            }
            float w = font.width(KotobaDraw.jp(t.t));
            if (ruby != null) w = Math.max(w, font.width(KotobaDraw.jp(ruby)) * 0.5f);
            out.add(new Cell(t.t, ruby, pre, base, w));
        }
        return out;
    }

    private static List<List<Cell>> wrapCells(List<Cell> cells, int maxW) {
        List<List<Cell>> rows = new ArrayList<>();
        List<Cell> row = new ArrayList<>();
        float used = 0;
        for (Cell c : cells) {
            boolean punct = c.ruby == null && c.text.codePoints().allMatch(cp -> "、。！？!?…〜 　「」".indexOf(cp) >= 0);
            if (!row.isEmpty() && used + c.width > maxW && !punct) {
                rows.add(row);
                row = new ArrayList<>();
                used = 0;
            }
            row.add(c);
            used += c.width;
        }
        if (!row.isEmpty()) rows.add(row);
        return rows;
    }
}
