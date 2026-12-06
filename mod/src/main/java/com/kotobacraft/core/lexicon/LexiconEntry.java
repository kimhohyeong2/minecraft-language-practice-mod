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
            for (JaSentence s : ja.phraseChoices()) {
                if (s.morae == null) s.morae = new ArrayList<>();
                if (s.contour == null) s.contour = new ArrayList<>();
            }
        }
        if (en != null && en.stressSyllables == null) en.stressSyllables = new ArrayList<>();
    }
}
