package com.kotobacraft.core.lexicon;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verb / adjective cards ("동사 카드"): one lexicon entry per dictionary form found in sentence glosses, so the verbs
 * the learner meets inside sentences get their own mastery level. Ids: {@code kotoba:verb/<base_r>}, {@code kotoba:adj/<base_r>}.
 */
public final class WordCards {
    public static final String VERB_PREFIX = "kotoba:verb/";
    public static final String ADJ_PREFIX = "kotoba:adj/";
    public static final int MAX_EXAMPLES = 3;

    private WordCards() {}

    public static boolean isCard(String id) {
        return id != null && (id.startsWith(VERB_PREFIX) || id.startsWith(ADJ_PREFIX));
    }

    /** Card id for a gloss token, or null when the token is not a verb/adjective with a base form and reading. */
    public static String cardId(LexiconEntry.Gloss t) {
        if (t == null || !t.isInflecting() || blank(t.base) || blank(t.baseR)) return null;
        return ("verb".equals(t.pos) ? VERB_PREFIX : ADJ_PREFIX) + t.baseR.trim();
    }

    /** Generates cards from every glossed sentence (and glossed word entry) in {@code entries}; existing cards are skipped. */
    public static Map<String, LexiconEntry> generate(Collection<LexiconEntry> entries) {
        Map<String, LexiconEntry> cards = new LinkedHashMap<>();
        for (LexiconEntry e : entries) {
            if (e == null || e.ja == null || isCard(e.id)) continue;
            for (LexiconEntry.JaSentence s : sources(e)) {
                if (s.gloss == null) continue;
                for (LexiconEntry.Gloss t : s.gloss) {
                    String id = cardId(t);
                    if (id == null) continue;
                    LexiconEntry card = cards.computeIfAbsent(id, k -> newCard(k, t));
                    addExample(card, s);
                }
            }
        }
        for (LexiconEntry c : cards.values()) c.normalize();
        return cards;
    }

    /** Card ids whose verb/adjective appeared in what the player was shown for {@code e} (sentence or glossed word). */
    public static List<String> cardIdsShown(LexiconEntry e, boolean phrase, String shown) {
        List<String> out = new ArrayList<>();
        if (e == null || e.ja == null || isCard(e.id)) return out;
        List<LexiconEntry.Gloss> gloss = null;
        if (phrase) {
            if (shown == null || shown.isBlank()) return out;
            for (LexiconEntry.JaSentence s : e.ja.phraseChoices()) {
                String head = s.kanji != null ? s.kanji : s.kana;
                if (head != null && !head.isBlank() && shown.startsWith(head)) {
                    gloss = s.gloss;
                    break;
                }
            }
        } else {
            gloss = e.ja.gloss;
        }
        if (gloss == null) return out;
        for (LexiconEntry.Gloss t : gloss) {
            String id = cardId(t);
            if (id != null && !out.contains(id)) out.add(id);
        }
        return out;
    }

    private static List<LexiconEntry.JaSentence> sources(LexiconEntry e) {
        List<LexiconEntry.JaSentence> out = new ArrayList<>(e.ja.phraseChoices());
        if (e.ja.gloss != null && e.hasJa()) {
            // A glossed word entry (a short phrase) is itself an example.
            LexiconEntry.JaSentence s = new LexiconEntry.JaSentence();
            s.kanji = e.jaHeadline();
            s.kana = e.ja.kana;
            s.ko = e.ko;
            s.morae = new ArrayList<>(e.ja.morae);
            s.contour = new ArrayList<>(e.ja.contour);
            s.gloss = e.ja.gloss;
            out.add(s);
        }
        return out;
    }

    private static LexiconEntry newCard(String id, LexiconEntry.Gloss t) {
        LexiconEntry c = new LexiconEntry();
        c.id = id;
        c.category = "verb".equals(t.pos) ? "verb" : "adj";
        c.icon = "minecraft:writable_book";
        c.ko = !blank(t.baseKo) ? t.baseKo : (t.ko != null ? t.ko : "");
        c.ja = new LexiconEntry.Ja();
        c.ja.kanji = t.base;
        c.ja.kana = t.baseR;
        c.ja.display = t.baseR;
        c.ja.morae = morae(t.baseR);
        return c;
    }

    private static void addExample(LexiconEntry card, LexiconEntry.JaSentence s) {
        if (s.kana == null || s.kana.isBlank() || card.ja.sentences.size() >= MAX_EXAMPLES) return;
        for (LexiconEntry.JaSentence x : card.ja.sentences) if (s.kana.equals(x.kana)) return;
        card.ja.sentences.add(s);
    }

    /** Splits kana into morae; small ゃゅょぁぃぅぇぉゎ (and katakana equivalents) attach to the previous one. */
    static List<String> morae(String kana) {
        List<String> out = new ArrayList<>();
        if (kana == null) return out;
        for (int i = 0; i < kana.length(); i++) {
            char c = kana.charAt(i);
            if (Character.isWhitespace(c)) continue;
            if ("ゃゅょぁぃぅぇぉゎャュョァィゥェォヮ".indexOf(c) >= 0 && !out.isEmpty()) {
                out.set(out.size() - 1, out.getLast() + c);
            } else {
                out.add(String.valueOf(c));
            }
        }
        return out;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
