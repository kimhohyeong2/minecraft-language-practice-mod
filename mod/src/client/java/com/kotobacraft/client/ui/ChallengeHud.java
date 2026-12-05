package com.kotobacraft.client.ui;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.client.ChallengeController;
import com.kotobacraft.client.ChallengeController.Active;
import com.kotobacraft.client.ClientState;
import com.kotobacraft.client.KotobaKeys;
import com.kotobacraft.client.voice.SpeechService;
import com.kotobacraft.client.voice.VoiceAttempt;
import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.srs.PlayerKotobaState;
import com.kotobacraft.core.srs.Tier;
import com.kotobacraft.speech.EvaluateResponse;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/** The non-intrusive challenge card (top-centre by default, configurable corner). */
public final class ChallengeHud implements HudElement {
    public static final int W = 240;

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        Active a = ChallengeController.current();
        if (a == null) return;
        render(g, mc.font, a, KotobaCraft.config(), g.guiWidth());
    }

    static void render(GuiGraphicsExtractor g, Font font, Active a, KotobaConfig cfg, int guiWidth) {
        long now = System.currentTimeMillis();
        ChallengePrompt p = a.prompt;
        PlayerKotobaState st = ClientState.get();
        float scale = (float) cfg.hudScale;
        int w = W;
        float textScale = (float) cfg.textScale;
        String headline = a.hideWord() ? "？？？" : p.headline();
        float headlineScale = Math.max(textScale, headline.length() <= 6 ? 1.9f : (headline.length() <= 10 ? 1.55f : 1.35f));
        String furigana = a.hideReading() ? null : p.furigana();
        String meaning = p.meaningKo() + (p.isJapanese() ? "" : "  (EN)")
                + (a.hideReading() ? "   [" + KotobaKeys.label(KotobaKeys.HEAR) + "] 힌트" : "");
        String keys = "[" + KotobaKeys.label(KotobaKeys.HEAR) + "] 듣기  "
                + (cfg.micMode.wire.equals("ptt") && KotobaKeys.bound(KotobaKeys.TALK)
                    ? "[" + KotobaKeys.label(KotobaKeys.TALK) + "] 말하기" : "말하면 자동 인식");
        SpeechService svc = SpeechService.get();
        String status = statusLine(a, svc);
        List<FormattedCharSequence> readingLines = furigana == null || furigana.isBlank() ? List.of()
                : font.split(Component.literal(furigana), (int) ((w - 16) / textScale));
        List<FormattedCharSequence> wordLines = font.split(Component.literal(headline), (int) ((w - 16) / headlineScale));
        List<FormattedCharSequence> meaningLines = font.split(Component.literal(meaning), (int) ((w - 16) / textScale));
        List<FormattedCharSequence> footerLines = font.split(Component.literal(status.isEmpty() ? keys : keys + "   " + status),
                (int) ((w - 23) / textScale));
        int lineHeight = (int) Math.ceil(font.lineHeight * textScale);
        int headlineLineHeight = (int) Math.ceil(font.lineHeight * headlineScale);
        int y = 4;
        int readingY = y + 28;
        int wordY = readingY + readingLines.size() * lineHeight + (readingLines.isEmpty() ? 0 : 2);
        int meaningY = wordY + wordLines.size() * headlineLineHeight + 2;
        int diagramY = meaningY + meaningLines.size() * lineHeight + 5;
        int oy = diagramY + 28;
        int footerY = oy + 28;
        int resultY = footerY + footerLines.size() * lineHeight + 3;
        int h = resultY - y + 2;
        if (a.end != null) h += (int) Math.ceil(font.lineHeight * 2.6f) + font.lineHeight + 3;
        int x = switch (cfg.hudAnchor) {
            case TOP_LEFT -> 4;
            case TOP_RIGHT -> Math.round(guiWidth / scale) - w - 4;
            default -> Math.round(guiWidth / scale / 2f - w / 2f);
        };
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);

        KotobaDraw.Palette pal = switch (a.kind) {
            case LUCKY, HAGGLE -> KotobaDraw.PARCHMENT;
            case SHOUT -> KotobaDraw.DEEPSLATE;
            default -> KotobaDraw.STONE;
        };
        boolean dark = pal != KotobaDraw.PARCHMENT;
        int text = dark ? 0xFFFFFFFF : 0xFF21180F;
        int sub = dark ? 0xFFB8B8B8 : 0xFF6B5330;
        KotobaDraw.panel(g, x, y, w, h, pal);
        int fever = st.activeFeverLevel(now);
        if (fever > 0) KotobaDraw.feverFrame(g, x, y, w, h, now, fever);

        // --- header: icon, title, mastery, combo
        KotobaDraw.inset(g, x + 5, y + 5, 20, 20, dark ? 0xFF8B8B8B : 0xFFCBB98A);
        g.item(a.icon, x + 7, y + 7);
        int lx = x + 28;
        if (a.count > 1) {
            g.text(font, "×" + a.count, lx, y + 17, sub, false);
            lx += font.width("×" + a.count) + 4;
        }
        int titleColor = a.kind == ChallengeKind.SHOUT ? KotobaDraw.RED : (dark ? KotobaDraw.GOLD : 0xFF8A5A00);
        g.text(font, a.kind.titleJa, x + 28, y + 6, titleColor, dark);
        g.text(font, a.kind.titleKo, x + 30 + font.width(a.kind.titleJa), y + 6, sub, false);
        int right = x + w - 6;
        if (a.kind.itemBound) KotobaDraw.stars(g, right - 30, y + 18, a.level);
        int bx = right;
        if (st.combo > 0) {
            String c = "×" + st.combo + " COMBO";
            bx -= font.width(c) + 6;
            KotobaDraw.badge(g, font, c, bx, y + 5, fever > 0 ? 0xFFB8860B : 0xFF3E6B2A, 0xFFFFFFFF);
        }
        if (st.shieldCharges > 0) {
            bx -= font.width("盾") + 8;
            KotobaDraw.badge(g, font, "盾", bx, y + 5, 0xFF2A4F8A, 0xFFFFFFFF);
        }
        if (fever > 0) g.text(font, "言霊フィーバー Lv." + fever, lx, y + 17, KotobaDraw.GOLD, dark);

        // --- prompt: headline + furigana + Korean
        int cx = x + w / 2;
        drawLines(g, font, readingLines, cx, readingY, textScale, text, true);
        drawLines(g, font, wordLines, cx, wordY, headlineScale, text, true);
        drawLines(g, font, meaningLines, cx, meaningY, textScale, text, true);

        // --- pitch accent diagram
        if (!p.morae().isEmpty() && !p.contour().isEmpty()) {
            int n = Math.min(p.morae().size(), p.contour().size());
            int cell = Math.max(10, Math.min(16, (w - 20) / Math.max(1, n)));
            List<String> measured = measuredLabels(a.lastEval);
            List<String> labels = a.hideReading() ? java.util.Collections.nCopies(p.morae().size(), "・") : p.morae();
            KotobaDraw.pitchDiagram(g, font, cx - n * cell / 2, diagramY, labels, p.contour(), measured, cell,
                    dark ? 0xFFDDDDDD : 0xFF5A4020, text);
        }

        // --- oscilloscope: expected contour + live waveform + live/result F0
        int ox = x + 8, ow = w - 16, oh = 18;
        KotobaDraw.inset(g, ox, oy, ow, oh, 0xFF101418);
        KotobaDraw.contourGuide(g, ox + 2, oy + 1, ow - 4, oh - 2, p.contour(), 0x55FFC72C);
        boolean capturing = svc.recorder().isCapturing();
        if (svc.recorder().isOpen()) {
            KotobaDraw.waveform(g, ox + 1, oy + 1, ow - 2, oh - 2, svc.recorder().levelHistory(), capturing ? 0xFF4FD16A : 0x8040A050);
            KotobaDraw.curve(g, ox + 1, oy + 1, ow - 2, oh - 2, KotobaDraw.hzToSemitones(svc.recorder().pitchHistory()), 8, KotobaDraw.CYAN);
        }
        if (a.lastEval != null && !a.lastEval.f0CurveNormalized.isEmpty()) {
            double[] c = a.lastEval.f0CurveNormalized.stream().mapToDouble(Double::doubleValue).toArray();
            KotobaDraw.curve(g, ox + 2, oy + 1, ow - 4, oh - 2, c, 8, KotobaDraw.GOLD);
        }

        // --- timer gauge
        float frac = a.end != null ? 0f : a.remainingFraction(now);
        KotobaDraw.gauge(g, x + 8, oy + oh + 2, w - 16, 5, frac, now);

        // --- footer: keys + status
        drawLines(g, font, footerLines, x + 8, footerY, textScale, text, false);
        if (capturing && (now / 300) % 2 == 0) g.fill(x + w - 12, footerY + 1, x + w - 7, footerY + 6, KotobaDraw.RED);

        // --- feedback strip under the card
        String feedback = a.end != null ? a.end.message() : (a.lastEval != null ? a.lastEval.feedbackKo : svc.notice());
        if (feedback != null && !feedback.isBlank()) {
            List<FormattedCharSequence> lines = font.split(Component.literal(feedback), (int) ((w - 12) / textScale));
            int fy = y + h + 2;
            g.fill(x + 2, fy, x + w - 2, fy + lines.size() * lineHeight + 4, 0xC0000000);
            drawLines(g, font, lines, x + 6, fy + 2, textScale, 0xFFFFFFFF, false);
        }

        // --- result stamp
        if (a.end != null) resultStamp(g, font, a, x, resultY, w, now);
        g.pose().popMatrix();
    }

    private static void drawLines(GuiGraphicsExtractor g, Font font, List<FormattedCharSequence> lines,
                                  int x, int y, float scale, int color, boolean centered) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        for (int i = 0; i < lines.size(); i++) {
            FormattedCharSequence line = lines.get(i);
            g.text(font, line, centered ? -font.width(line) / 2 : 0, i * font.lineHeight, color, true);
        }
        g.pose().popMatrix();
    }

    private static String statusLine(Active a, SpeechService svc) {
        if (a.end != null) return "";
        if (a.submitted) return "판정 대기…";
        VoiceAttempt at = a.attempt;
        if (at == null) return "";
        String tries = a.attemptsLeft > 1 ? "" : "마지막 기회 ";
        return switch (at.phase()) {
            case LISTENING -> tries + (at.hearingVoice() ? "● 듣는 중" : (svc.client().isOnline() ? "대기" : "오프라인"));
            case RECORDING -> "● 녹음 중";
            case EVALUATING -> "평가 중…";
            default -> "";
        };
    }

    private static void resultStamp(GuiGraphicsExtractor g, Font font, Active a, int x, int y, int w, long now) {
        Tier t = Tier.valueOf(a.end.tier());
        String s;
        int c;
        switch (t) {
            case PERFECT -> { s = "完璧！"; c = KotobaDraw.GOLD; }
            case GOOD -> { s = "合格！"; c = KotobaDraw.GREEN; }
            case TIMEOUT -> { s = a.end.shieldUsed() ? "盾！" : "時間切れ"; c = a.end.shieldUsed() ? KotobaDraw.CYAN : KotobaDraw.RED; }
            case SKIPPED -> { s = "スキップ"; c = KotobaDraw.GRAY; }
            default -> { s = a.end.shieldUsed() ? "盾！" : "失敗…"; c = a.end.shieldUsed() ? KotobaDraw.CYAN : KotobaDraw.RED; }
        }
        float pop = Math.min(1f, (now - a.endShownAtMs) / 180f);
        float sc = 2.6f - 0.6f * pop;
        float sw = font.width(s) * sc;
        KotobaDraw.scaledText(g, font, s, x + w / 2f - sw / 2f, y, sc, c, true);
        if (a.lastEval != null && t != Tier.SKIPPED && !a.lastEval.offlineMock) {
            String sc2 = String.format("発音 %d%%  アクセント %d%%", Math.round(a.lastEval.pronunciationScore * 100), Math.round(a.lastEval.pitchScore * 100));
            g.text(font, sc2, x + w / 2 - font.width(sc2) / 2, y + Math.round(font.lineHeight * sc) + 1, 0xFFFFFFFF, true);
        }
    }

    static List<String> measuredLabels(EvaluateResponse r) {
        if (r == null || r.moraResults.isEmpty()) return null;
        List<String> out = new ArrayList<>();
        for (EvaluateResponse.MoraResult m : r.moraResults) out.add(m.measuredPitch == null ? "" : m.measuredPitch);
        return out;
    }

    static List<String> wrap(Font font, String s, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (font.width(line.toString() + ch) > width) {
                out.add(line.toString());
                line.setLength(0);
                if (out.size() == 3) break;
            }
            line.append(ch);
        }
        if (line.length() > 0 && out.size() < 3) out.add(line.toString());
        return out;
    }
}
