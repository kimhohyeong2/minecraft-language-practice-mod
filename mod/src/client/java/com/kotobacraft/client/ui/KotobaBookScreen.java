package com.kotobacraft.client.ui;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.client.ClientState;
import com.kotobacraft.client.Icons;
import com.kotobacraft.client.voice.SpeechService;
import com.kotobacraft.client.voice.VoiceAttempt;
import com.kotobacraft.core.config.Options.MicMode;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.PromptBuilder;
import com.kotobacraft.core.srs.MasteryRecord;
import com.kotobacraft.core.srs.PlayerKotobaState;
import com.kotobacraft.core.srs.SrsMath;
import com.kotobacraft.core.srs.Tier;
import com.kotobacraft.speech.EvaluateResponse;
import com.kotobacraft.speech.HealthResponse;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** 言霊図鑑 (J): searchable word book with mastery stars, pitch diagrams, native TTS and a risk-free Practice Mode. */
public final class KotobaBookScreen extends net.minecraft.client.gui.screens.Screen {
    private enum Filter {
        ALL("全部"), LEARNED("習得"), DUE("復習"), NEW("未学習");
        final String label;
        Filter(String l) { label = l; }
    }

    private static final int ROW_H = 18;
    private static String lastSelected;

    private EditBox search;
    private Filter filter = Filter.ALL;
    private List<LexiconEntry> rows = new ArrayList<>();
    private LexiconEntry selected;
    private int scroll;
    private boolean phraseView;
    private boolean englishView;
    private VoiceAttempt practice;
    private EvaluateResponse practiceResult;
    private Button practiceBtn;
    private Button filterBtn;
    private Button phraseBtn;
    private Button langBtn;

    private int bx, by, bw, bh, lw;
    private int learnedN, masteredN, dueN, totalN, statTick;

    public KotobaBookScreen() {
        super(Component.literal("言霊図鑑"));
    }

    @Override
    protected void init() {
        bw = Math.min(width - 16, 460);
        bh = Math.min(height - 16, 256);
        bx = (width - bw) / 2;
        by = (height - bh) / 2;
        lw = Math.min(160, bw / 3 + 10);

        String prev = search != null ? search.getValue() : "";
        search = new EditBox(font, bx + 7, by + 20, lw - 14, 14, Component.literal("search"));
        search.setHint(Component.literal("検索 / 검색…"));
        search.setValue(prev);
        search.setResponder(s -> refresh());
        addRenderableWidget(search);
        filterBtn = addRenderableWidget(Button.builder(Component.literal(filter.label), b -> {
            filter = Filter.values()[(filter.ordinal() + 1) % Filter.values().length];
            b.setMessage(Component.literal(filter.label));
            refresh();
        }).bounds(bx + 7, by + 37, 52, 14).build());

        int rx = bx + lw + 6;
        int rw = bw - lw - 6;
        int btnY = by + bh - 22;
        int bwid = (rw - 16) / 4;
        addRenderableWidget(Button.builder(Component.literal("▶ 듣기"), b -> hear()).bounds(rx + 6, btnY, bwid - 2, 16).build());
        practiceBtn = addRenderableWidget(Button.builder(Component.literal("● 연습"), b -> togglePractice()).bounds(rx + 6 + bwid, btnY, bwid - 2, 16).build());
        phraseBtn = addRenderableWidget(Button.builder(Component.literal("単語/文"), b -> {
            phraseView = !phraseView;
            resetPractice();
        }).bounds(rx + 6 + 2 * bwid, btnY, bwid - 2, 16).build());
        langBtn = addRenderableWidget(Button.builder(Component.literal("JA/EN"), b -> {
            englishView = !englishView;
            resetPractice();
        }).bounds(rx + 6 + 3 * bwid, btnY, bwid - 2, 16).build());
        refresh();
        if (selected == null && lastSelected != null) selected = KotobaCraft.lexicon().get(lastSelected);
        if (selected == null && !rows.isEmpty()) selected = rows.get(0);
        SpeechService.get().client().health();
    }

    private void computeProgress() {
        PlayerKotobaState st = ClientState.get();
        long now = System.currentTimeMillis();
        int learned = 0, mastered = 0, due = 0;
        List<LexiconEntry> all = KotobaCraft.lexicon().search("");
        for (LexiconEntry e : all) {
            MasteryRecord r = st.peek(e.id);
            if (r == null || r.level < 1) continue;
            learned++;
            if (r.level >= 5) mastered++;
            if (r.isDue(now)) due++;
        }
        learnedN = learned;
        masteredN = mastered;
        dueN = due;
        totalN = all.size();
    }

    private void refresh() {
        computeProgress();
        PlayerKotobaState st = ClientState.get();
        long now = System.currentTimeMillis();
        rows = new ArrayList<>();
        for (LexiconEntry e : KotobaCraft.lexicon().search(search == null ? "" : search.getValue())) {
            MasteryRecord r = st.peek(e.id);
            boolean ok = switch (filter) {
                case ALL -> true;
                case LEARNED -> r != null && r.level >= 1;
                case DUE -> r != null && r.level >= 1 && r.isDue(now);
                case NEW -> r == null || r.level == 0;
            };
            if (ok) rows.add(e);
        }
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rows.size() - visibleRows())));
    }

    private int listTop() { return by + 68; }
    private int visibleRows() { return Math.max(1, (by + bh - 8 - listTop()) / ROW_H); }

    private ChallengePrompt prompt() {
        if (selected == null) return null;
        boolean en = englishView ? selected.hasEn() : !selected.hasJa();
        return en ? PromptBuilder.english(selected, phraseView) : PromptBuilder.japanese(selected, phraseView);
    }

    private void hear() {
        ChallengePrompt p = prompt();
        if (p != null) SpeechService.get().speak(p.language(), p.ttsText());
    }

    private void togglePractice() {
        ChallengePrompt p = prompt();
        if (p == null) return;
        if (practice != null && practice.phase() == VoiceAttempt.Phase.RECORDING) {
            practice.pttRelease();
            return;
        }
        if (practice != null && practice.phase() == VoiceAttempt.Phase.LISTENING) {
            if (KotobaCraft.config().micMode == MicMode.VAD && SpeechService.get().recorder().isOpen()) {
                resetPractice();
                return;
            }
            practice.pttPress();
            return;
        }
        SpeechService.get().ensureSidecar();
        practiceResult = null;
        practice = new VoiceAttempt(p, r -> practiceResult = r);
        practice.start();
        if (KotobaCraft.config().micMode != MicMode.VAD || !SpeechService.get().recorder().isOpen()) practice.pttPress();
    }

    private void resetPractice() {
        if (practice != null) practice.cancel();
        practice = null;
        practiceResult = null;
    }

    @Override
    public void tick() {
        if (++statTick % 20 == 0) computeProgress();
        if (practiceBtn != null) {
            String label = "● 연습";
            if (practice != null) {
                label = switch (practice.phase()) {
                    case LISTENING -> KotobaCraft.config().micMode == MicMode.VAD ? "■ 취소" : "● 녹음";
                    case RECORDING -> "■ 정지";
                    case EVALUATING -> "평가 중";
                    default -> "● 다시";
                };
            }
            practiceBtn.setMessage(Component.literal(label));
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (mx >= bx + 6 && mx < bx + lw - 6 && my >= listTop() && my < listTop() + visibleRows() * ROW_H) {
            int idx = scroll + (int) ((my - listTop()) / ROW_H);
            if (idx >= 0 && idx < rows.size()) {
                selected = rows.get(idx);
                lastSelected = selected.id;
                resetPractice();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (mx < bx + lw) {
            scroll = Math.max(0, Math.min(Math.max(0, rows.size() - visibleRows()), scroll - (int) Math.signum(sy)));
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractBackground(g, mouseX, mouseY, partial);
        // book cover + two parchment pages
        g.fill(bx - 4, by - 4, bx + bw + 4, by + bh + 4, 0xFF000000);
        g.fill(bx - 3, by - 3, bx + bw + 3, by + bh + 3, 0xFF5B3A1E);
        g.fill(bx - 3, by - 3, bx + bw + 3, by - 2, 0xFF7D5530);
        KotobaDraw.panel(g, bx, by, lw, bh, KotobaDraw.PARCHMENT);
        KotobaDraw.panel(g, bx + lw + 6, by, bw - lw - 6, bh, KotobaDraw.PARCHMENT);
        g.fill(bx + lw, by + 2, bx + lw + 6, by + bh - 2, 0xFF3E2610);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractRenderState(g, mouseX, mouseY, partial);
        Font f = font;
        int ink = KotobaDraw.PARCHMENT.text();
        g.text(f, "言霊図鑑", bx + 8, by + 7, 0xFF7A1F12, false);
        PlayerKotobaState st = ClientState.get();
        String stats = "XP " + st.kotobaXp + "  最高" + st.bestCombo;
        g.text(f, stats, bx + lw - 8 - f.width(stats), by + 7, 0xFF6B5330, false);
        String count = rows.size() + "/" + KotobaCraft.lexicon().size();
        g.text(f, count, bx + 64, by + 40, 0xFF6B5330, false);
        renderProgress(g, f);
        renderList(g, f, mouseX, mouseY);
        renderDetail(g, f, ink);
    }

    /** 学習進捗: 배운 단어 · 마스터(Lv5) · 복습 대기 + mastered/total bar, between the filter row and the list. */
    private void renderProgress(GuiGraphicsExtractor g, Font f) {
        int x = bx + 7, w = lw - 14, y = by + 54;
        String full = "배운 단어 " + learnedN + "개 · 마스터(Lv5) " + masteredN + "개 · 복습 대기 " + dueN + "개";
        String mid = "배운 " + learnedN + " · 마스터 " + masteredN + " · 복습 " + dueN;
        String text = f.width(full) <= w ? full : f.width(mid) <= w ? mid : f.plainSubstrByWidth(mid, w);
        g.text(f, text, x, y, 0xFF3B2A14, false);
        if (dueN > 0 && f.width(text) + 6 <= w) g.text(f, "!", x + w - f.width("!"), y, KotobaDraw.RED, false);
        int barY = y + 9;
        g.fill(x, barY, x + w, barY + 3, 0xFF3B2A14);
        int inner = w - 2;
        if (totalN > 0) {
            int lw2 = (int) ((long) inner * learnedN / totalN);
            int mw = (int) ((long) inner * masteredN / totalN);
            g.fill(x + 1, barY + 1, x + 1 + lw2, barY + 2, 0xFF8A7650);
            g.fill(x + 1, barY + 1, x + 1 + mw, barY + 2, KotobaDraw.GOLD);
        }
    }

    private void renderList(GuiGraphicsExtractor g, Font f, int mx, int my) {
        PlayerKotobaState st = ClientState.get();
        long now = System.currentTimeMillis();
        int x = bx + 6, w = lw - 12, top = listTop();
        KotobaDraw.inset(g, x, top - 2, w, visibleRows() * ROW_H + 4, 0x30000000);
        for (int i = 0; i < visibleRows() && scroll + i < rows.size(); i++) {
            LexiconEntry e = rows.get(scroll + i);
            int ry = top + i * ROW_H;
            boolean sel = e == selected;
            boolean hover = mx >= x && mx < x + w && my >= ry && my < ry + ROW_H;
            if (sel) g.fill(x + 1, ry, x + w - 1, ry + ROW_H, 0x60FFFFFF);
            else if (hover) g.fill(x + 1, ry, x + w - 1, ry + ROW_H, 0x30FFFFFF);
            g.item(Icons.forEntry(e, null), x + 2, ry + 1);
            MasteryRecord r = st.peek(e.id);
            String head = e.hasJa() ? e.jaHeadline() : e.en.word;
            int color = r == null ? 0xFF8A7650 : 0xFF3B2A14;
            Component label = e.hasJa() ? KotobaDraw.jp(head) : Component.literal(head);
            if (f.width(label) > w - 56) {
                String cut = f.substrByWidth(label, w - 56).getString();
                label = e.hasJa() ? KotobaDraw.jp(cut) : Component.literal(cut);
            }
            g.text(f, label, x + 21, ry + 5, color, false);
            if (r != null && r.level >= 1 && r.isDue(now)) g.text(f, "!", x + w - 36, ry + 5, KotobaDraw.RED, false);
            int lvl = r == null ? 0 : r.level;
            for (int s = 0; s < 5; s++) g.fill(x + w - 30 + s * 5, ry + 7, x + w - 27 + s * 5, ry + 10, s < lvl ? KotobaDraw.GOLD_DARK : 0x40000000);
        }
        if (rows.size() > visibleRows()) {
            int trackH = visibleRows() * ROW_H;
            int th = Math.max(8, trackH * visibleRows() / rows.size());
            int ty = top + (trackH - th) * scroll / Math.max(1, rows.size() - visibleRows());
            g.fill(x + w + 1, ty, x + w + 3, ty + th, 0xFF6B5330);
        }
    }

    private void renderDetail(GuiGraphicsExtractor g, Font f, int ink) {
        int rx = bx + lw + 6, rw = bw - lw - 6;
        if (selected == null) {
            g.text(f, "単語を選んでください", rx + 10, by + 12, ink, false);
            return;
        }
        ChallengePrompt p = prompt();
        LexiconEntry e = selected;
        PlayerKotobaState st = ClientState.get();
        MasteryRecord r = st.peek(e.id);
        long now = System.currentTimeMillis();

        // big icon in a slot
        KotobaDraw.inset(g, rx + 8, by + 8, 36, 36, 0xFF8B8B8B);
        ItemStack icon = Icons.forEntry(e, null);
        g.pose().pushMatrix();
        g.pose().translate(rx + 10, by + 10);
        g.pose().scale(2f, 2f);
        g.item(icon, 0, 0);
        g.pose().popMatrix();

        // headline + ruby
        int cx = rx + 50 + (rw - 56) / 2;
        float hs = p.headline().length() <= 6 ? 2.0f : (p.headline().length() <= 10 ? 1.4f : 1.0f);
        int used = KotobaDraw.ruby(g, f, p.headline(), p.furigana(), cx, by + 8, hs, ink, 0xFF7A5A2A, false);
        String meaning = p.meaningKo();
        g.text(f, meaning, cx - f.width(meaning) / 2, by + 10 + used, 0xFF6B5330, false);
        boolean breakdownTop = drawBreakdown(g, f, p, rx + 50, by + 20 + used, rw - 56, by + 49);

        // mastery line
        int my = by + 50;
        int lvl = r == null ? 0 : r.level;
        KotobaDraw.stars(g, rx + 10, my, lvl);
        String status;
        if (r == null) status = "未学習 · 아직 만나지 않은 단어";
        else if (r.level == 0) status = "Lv.0 · 다시 도전!";
        else if (r.isDue(now)) status = "Lv." + r.level + " · 復習タイム! 손에 들면 복습";
        else status = "Lv." + r.level + " · 보호 " + fmtDuration(SrsMath.remainingMs(r, now)) + " 남음";
        g.text(f, status, rx + 44, my, ink, false);
        String cat = "[" + e.category + "]  " + (r != null ? "✔" + r.passes + " ★" + r.perfects + " ✖" + r.fails : "");
        g.text(f, cat, rx + 10, my + 10, 0xFF6B5330, false);

        // pitch diagram
        int dy = my + 26;
        if (!p.morae().isEmpty() && !p.contour().isEmpty()) {
            int n = Math.min(p.morae().size(), p.contour().size());
            int cell = Math.max(10, Math.min(18, (rw - 24) / Math.max(1, n)));
            String accent = p.isJapanese() ? accentName(p) : "stress";
            g.text(f, accent, rx + 10, dy - 2, 0xFF7A1F12, false);
            KotobaDraw.pitchDiagram(g, f, rx + rw / 2 - n * cell / 2, dy + 8, p.morae(), p.contour(),
                    ChallengeHud.measuredLabels(practiceResult), cell, 0xFF5A4020, ink);
        }

        // English line
        // No room under the headline: the breakdown takes the English line's slot instead.
        boolean breakdownLow = !breakdownTop && drawBreakdown(g, f, p, rx + 10, dy + 36, rw - 20, dy + 46);
        if (!breakdownLow && e.hasEn() && p.isJapanese()) {
            String en = "EN: " + e.en.word + (e.en.ipa != null && !e.en.ipa.isBlank() ? "  " + e.en.ipa : "");
            g.text(f, en, rx + 10, dy + 36, 0xFF4A5A7A, false);
        }

        // practice oscilloscope + scores
        int oy = dy + 48, oh = 26, ox = rx + 8, ow = rw - 16;
        if (oy + oh + 34 < by + bh - 22) {
            KotobaDraw.inset(g, ox, oy, ow, oh, 0xFF101418);
            KotobaDraw.contourGuide(g, ox + 2, oy + 1, ow - 4, oh - 2, p.contour(), 0x66FFC72C);
            SpeechService svc = SpeechService.get();
            if (practice != null && svc.recorder().isOpen()) {
                KotobaDraw.waveform(g, ox + 1, oy + 1, ow - 2, oh - 2, svc.recorder().levelHistory(), 0xFF4FD16A);
                KotobaDraw.curve(g, ox + 1, oy + 1, ow - 2, oh - 2, KotobaDraw.hzToSemitones(svc.recorder().pitchHistory()), 8, KotobaDraw.CYAN);
            }
            if (practiceResult != null && !practiceResult.f0CurveNormalized.isEmpty()) {
                double[] c = practiceResult.f0CurveNormalized.stream().mapToDouble(Double::doubleValue).toArray();
                KotobaDraw.curve(g, ox + 2, oy + 1, ow - 4, oh - 2, c, 8, KotobaDraw.GOLD);
            }
            int sy = oy + oh + 3;
            if (practiceResult != null) {
                Tier t = Tier.fromWire(practiceResult.tier, practiceResult.passed);
                String tier = practiceResult.retry ? "もう一度" : switch (t) {
                    case PERFECT -> "完璧！ Perfect";
                    case GOOD -> "合格！ Good";
                    case SKIPPED -> "スキップ";
                    default -> "惜しい… Fail";
                };
                int tc = t == Tier.PERFECT ? 0xFFB8860B : t == Tier.GOOD ? 0xFF2E7D32 : 0xFFB3261E;
                g.text(f, tier, ox, sy, tc, false);
                bar(g, f, "発音", practiceResult.pronunciationScore, ox + 90, sy, ow - 90);
                bar(g, f, "高低", practiceResult.pitchScore, ox + 90, sy + 10, ow - 90);
                List<String> lines = ChallengeHud.wrap(f, practiceResult.feedbackKo, ow);
                for (int i = 0; i < Math.min(2, lines.size()); i++) g.text(f, lines.get(i), ox, sy + 21 + i * 9, 0xFF3B2A14, false);
            } else if (practice != null) {
                g.text(f, practice.status(), ox, sy, ink, false);
            } else {
                g.text(f, "● 연습: 아이템을 잃지 않고 발음·억양 연습", ox, sy, 0xFF6B5330, false);
            }
        }

        // sidecar status footer
        String side = sidecarStatus();
        g.text(f, side, rx + rw - 6 - f.width(side), by + bh - 32, SpeechService.get().client().isOnline() ? 0xFF2E7D32 : 0xFF9A6A2A, false);
    }

    private static void bar(GuiGraphicsExtractor g, Font f, String label, double v, int x, int y, int w) {
        g.text(f, label, x, y, 0xFF3B2A14, false);
        int bx = x + 26, bw = Math.max(10, w - 54);
        g.fill(bx, y + 1, bx + bw, y + 7, 0xFF3B2A14);
        g.fill(bx + 1, y + 2, bx + 1 + (int) ((bw - 2) * Math.max(0, Math.min(1, v))), y + 6, v >= 0.85 ? KotobaDraw.GOLD : v >= 0.6 ? KotobaDraw.GREEN : KotobaDraw.RED);
        g.text(f, Math.round(v * 100) + "%", bx + bw + 3, y, 0xFF3B2A14, false);
    }

    static String accentName(ChallengePrompt p) {
        if (p.isPhrase()) return "文のアクセント";
        int n = p.accentNucleus();
        int m = p.morae().size();
        if (n == 0) return "平板型 [0]";
        if (n == 1) return "頭高型 [1]";
        if (n == m) return "尾高型 [" + n + "]";
        return "中高型 [" + n + "]";
    }

    static String sidecarStatus() {
        var c = SpeechService.get().client();
        HealthResponse h = c.lastHealth();
        return switch (c.status()) {
            case ONLINE -> "音声エンジン ON" + (h != null && !h.asrBackend.isEmpty() ? " (" + h.asrBackend + ")" : "");
            case STARTING -> "音声エンジン 起動中…";
            case OFFLINE -> "音声エンジン OFF · " + KotobaCraft.config().offlineBehavior.wire;
            default -> "音声エンジン ?";
        };
    }

    static String fmtDuration(long ms) {
        long s = ms / 1000;
        if (s >= 3600) return (s / 3600) + "시간 " + (s % 3600 / 60) + "분";
        if (s >= 60) return (s / 60) + "분 " + (s % 60) + "초";
        return s + "초";
    }

    @Override
    public void removed() {
        resetPractice();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    /**
     * Gloss breakdown for the shown sentence's verbs/adjectives, e.g. "止まっちゃった ← 止まる(とまる) 멈추다 · 〜ちゃった = 〜해 버렸다".
     * One line, centred in {@code [x, x+w)}, shrunk to fit; cycles every 3 s when there are several. Draws nothing and
     * returns false when there is no breakdown or it would cross {@code maxBottom}.
     */
    private static boolean drawBreakdown(GuiGraphicsExtractor g, Font f, ChallengePrompt p, int x, int y, int w, int maxBottom) {
        if (!p.isJapanese() || !p.hasGloss()) return false;
        List<String> all = LexiconEntry.breakdowns(p.gloss());
        if (all.isEmpty() || y + f.lineHeight > maxBottom) return false;
        Component b = ChallengeHud.jpMixed(all.get((int) ((System.currentTimeMillis() / 3000) % all.size())));
        float sc = Math.min(1f, w / (float) Math.max(1, f.width(b)));
        if (sc < 0.6f) return false;
        float bw = f.width(b) * sc;
        KotobaDraw.scaledText(g, f, b, x + (w - bw) / 2f, y + (f.lineHeight * (1 - sc)) / 2f, sc, 0xFF7A1F12, false);
        return true;
    }
}
