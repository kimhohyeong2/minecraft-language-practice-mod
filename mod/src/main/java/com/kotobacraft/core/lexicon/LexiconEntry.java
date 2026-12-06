package com.kotobacraft.core.lexicon;

import java.util.ArrayList;
import java.util.List;

/** One lexicon entry, mirroring the schema in CONTRACTS.md §4 (snake_case JSON via {@code Json.SNAKE}). */
public final class LexiconEntry {
    public String id;
    public String category;
    public String icon;
    public String ko;
    public Ja ja;
    public En en;

    public static final class Ja {
        public String kanji;
        public String display;
        public String kana;
        public List<String> morae = new ArrayList<>();
        public int accentNucleus = -1;
        public List<String> contour = new ArrayList<>();
        public List<String> aliases = new ArrayList<>();
        public List<String> carrierPhrases = new ArrayList<>();
        public List<JaSentence> sentences = new ArrayList<>();
        public JaSentence sentence;
        /** Optional token breakdown for multi-token word entries (phrases). */
        public List<Gloss> gloss;

        public List<JaSentence> phraseChoices() {
            List<JaSentence> choices = new ArrayList<>();
            for (JaSentence s : sentences) {
                if (s != null && s.kana != null && !s.kana.isBlank()) choices.add(s);
            }
            if (sentence != null && sentence.kana != null && !sentence.kana.isBlank()) choices.add(sentence);
            return choices;
        }
    }

    public static final class JaSentence {
        public String kanji;
        public String kana;
        public List<String> morae = new ArrayList<>();
        public List<String> contour = new ArrayList<>();
        public String ko;
        /** Optional token-by-token breakdown; concatenated {@code t} equals {@link #kanji} (ignoring punctuation). */
        public List<Gloss> gloss;
    }

    /**
     * One token of a sentence gloss. JSON keys: t, r, ko, pos, base, base_r, base_ko, note
     * ({@code Json.SNAKE} maps {@code baseR}/{@code baseKo} to {@code base_r}/{@code base_ko}).
     */
    public static final class Gloss {
        public String t;
        public String r;
        public String ko;
        public String pos;
        public String base;
        public String baseR;
        public String baseKo;
        public String note;

        public Gloss() {}

        public Gloss(String t, String r, String ko, String pos) {
            this.t = t;
            this.r = r;
            this.ko = ko;
            this.pos = pos;
        }

        public boolean isInflecting() {
            return "verb".equals(pos) || "adj".equals(pos);
        }

        /** True when the surface contains kanji, i.e. furigana is useful. */
        public boolean hasKanji() {
            if (t == null) return false;
            return t.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN || c == '々');
        }

        /**
         * Learner breakdown such as "止まっちゃった ← 止まる(とまる) 멈추다 · 〜ちゃった = 〜해 버렸다",
         * or null when this token has no dictionary form or note to explain.
         */
        public String breakdown() {
            return breakdown(true);
        }

        /** @param withReading false omits the base-form reading (used while the HUD hides readings). */
        public String breakdown(boolean withReading) {
            boolean hasBase = base != null && !base.isBlank();
            boolean hasNote = note != null && !note.isBlank();
            if (!hasBase && !hasNote) return null;
            StringBuilder sb = new StringBuilder(t == null ? "" : t);
            if (hasBase && !base.equals(t)) {
                sb.append(" ← ").append(base);
                if (withReading && baseR != null && !baseR.isBlank() && !baseR.equals(base)) sb.append('(').append(baseR).append(')');
            }
            String meaning = baseKo != null && !baseKo.isBlank() ? baseKo : ko;
            if (meaning != null && !meaning.isBlank()) sb.append(' ').append(meaning);
            if (hasNote) sb.append(" · ").append(note);
            return sb.toString();
        }
    }

    /** Breakdown lines for the verbs/adjectives (with a base form or note) in a gloss; empty when none. */
    public static List<String> breakdowns(List<Gloss> gloss) {
        return breakdowns(gloss, true);
    }

    public static List<String> breakdowns(List<Gloss> gloss, boolean withReading) {
        List<String> out = new ArrayList<>();
        if (gloss == null) return out;
        for (Gloss t : gloss) {
            if (t == null || !t.isInflecting()) continue;
            String b = t.breakdown(withReading);
            if (b != null) out.add(b);
        }
        return out;
    }

    public static final class En {
        public String word;
        public String ipa;
        public List<String> stressSyllables = new ArrayList<>();
        public int primaryStressIndex = -1;
        public EnSentence sentence;
    }

    public static final class EnSentence {
        public String text;
        public String ko;
    }

    public boolean hasJa() {
        return ja != null && ja.kana != null && !ja.kana.isBlank();
    }

    public boolean hasEn() {
        return en != null && en.word != null && !en.word.isBlank();
    }

    /** Text shown as the headline (kanji/katakana form). */
    public String jaHeadline() {
        if (ja == null) return id;
        if (ja.kanji != null && !ja.kanji.isBlank()) return ja.kanji;
        return ja.display != null ? ja.display : ja.kana;
    }

    public boolean isValid() {
        return id != null && !id.isBlank() && (hasJa() || hasEn());
    }

    /** Fills in nulls so the rest of the code never needs null checks for lists. */
    void normalize() {
        if (category == null) category = "item";
        if (ko == null) ko = "";
        if (ja != null) {
            if (ja.morae == null) ja.morae = new ArrayList<>();
            if (ja.contour == null) ja.contour = new ArrayList<>();
            if (ja.aliases == null) ja.aliases = new ArrayList<>();
            if (ja.carrierPhrases == null) ja.carrierPhrases = new ArrayList<>();
            if (ja.display == null) ja.display = ja.kana;
            if (ja.sentences == null) ja.sentences = new ArrayList<>();
            ja.gloss = cleanGloss(ja.gloss);
            for (JaSentence s : ja.phraseChoices()) {
                if (s.morae == null) s.morae = new ArrayList<>();
                if (s.contour == null) s.contour = new ArrayList<>();
                s.gloss = cleanGloss(s.gloss);
            }
        }
        if (en != null && en.stressSyllables == null) en.stressSyllables = new ArrayList<>();
    }

    private static boolean ignorable(int c) {
        return Character.isWhitespace(c) || c == '\u3000' || "、。！？!?,.，．・…「」『』".indexOf(c) >= 0;
    }

    /**
     * Aligns gloss tokens against the displayed sentence: returns the tokens in order with the sentence's
     * punctuation/spaces inserted as plain tokens (pos "punct", no reading/meaning), so concatenating every
     * {@code t} reproduces {@code sentence} exactly. Returns null when the tokens do not match the sentence.
     */
    public static List<Gloss> alignGloss(String sentence, List<Gloss> gloss) {
        if (sentence == null || gloss == null || gloss.isEmpty()) return null;
        List<Gloss> out = new ArrayList<>();
        int pos = 0;
        for (Gloss t : gloss) {
            if (t == null || t.t == null || t.t.isEmpty()) continue;
            int start = pos;
            while (pos < sentence.length() && !sentence.startsWith(t.t, pos) && ignorable(sentence.charAt(pos))) pos++;
            if (pos > start) out.add(new Gloss(sentence.substring(start, pos), null, null, "punct"));
            if (!sentence.startsWith(t.t, pos)) return null;
            out.add(t);
            pos += t.t.length();
        }
        int start = pos;
        while (pos < sentence.length() && ignorable(sentence.charAt(pos))) pos++;
        if (pos < sentence.length()) return null;
        if (pos > start) out.add(new Gloss(sentence.substring(start), null, null, "punct"));
        return out;
    }

    /** Drops null/empty tokens; returns null when nothing is left (so re-serialised JSON stays unchanged). */
    static List<Gloss> cleanGloss(List<Gloss> gloss) {
        if (gloss == null) return null;
        List<Gloss> out = new ArrayList<>();
        for (Gloss t : gloss) if (t != null && t.t != null && !t.t.isEmpty()) out.add(t);
        return out.isEmpty() ? null : out;
    }
}
