package com.kotobacraft.core.lexicon;

import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Options.LearningMode;

import java.util.ArrayList;
import java.util.List;

/** Chooses language (JA/EN mix) and word vs. short-phrase form for a challenge. Deterministic given {@code roll}. */
public final class PromptBuilder {
    private PromptBuilder() {}

    /**
     * @param roll uniform random in [0,1) used for the language mix (pass a seeded value for reproducibility)
     */
    public static ChallengePrompt build(LexiconEntry e, ChallengeKind kind, int masteryLevel, KotobaConfig cfg, double roll) {
        boolean ja;
        if (!e.hasEn()) ja = true;
        else if (!e.hasJa()) ja = false;
        else ja = roll < cfg.languageMix.japaneseRatio;

        boolean eventPhrase = kind == ChallengeKind.SHOUT || kind == ChallengeKind.LUCKY || kind == ChallengeKind.HAGGLE
                || "event".equals(e.category);
        LearningMode lm = cfg.effectiveLearningMode();
        boolean wantPhrase = eventPhrase
                || lm == LearningMode.PHRASE
                || (lm == LearningMode.AUTO_PHRASE && masteryLevel >= cfg.autoPhraseMinLevel);
        return ja ? japanese(e, wantPhrase) : english(e, wantPhrase);
    }

    /** Word-form Japanese prompt (used by the Kotoba Book). */
    public static ChallengePrompt japanese(LexiconEntry e, boolean phrase) {
        LexiconEntry.Ja j = e.ja;
        if (phrase && j.sentence != null && j.sentence.kana != null && !j.sentence.kana.isBlank()) {
            LexiconEntry.JaSentence s = j.sentence;
            String headline = s.kanji != null ? s.kanji : s.kana;
            return new ChallengePrompt(e.id, e.category, "ja", "phrase", headline,
                    differs(headline, s.kana) ? s.kana : null,
                    s.ko != null ? s.ko : e.ko,
                    List.copyOf(s.morae), List.copyOf(s.contour), -1,
                    headline.replace(" ", "").replace("　", ""), s.kana,
                    List.of(s.kana), List.of(), headline);
        }
        String headline = e.jaHeadline();
        String reading = j.kana;
        return new ChallengePrompt(e.id, e.category, "ja", "word", headline,
                differs(headline, reading) ? reading : null, e.ko,
                List.copyOf(j.morae), List.copyOf(j.contour), j.accentNucleus,
                reading, j.kana, List.copyOf(j.aliases), List.copyOf(j.carrierPhrases), headline);
    }

    public static ChallengePrompt english(LexiconEntry e, boolean phrase) {
        LexiconEntry.En en = e.en;
        if (phrase && en.sentence != null && en.sentence.text != null && !en.sentence.text.isBlank()) {
            String t = en.sentence.text;
            return new ChallengePrompt(e.id, e.category, "en", "phrase", t, null,
                    en.sentence.ko != null ? en.sentence.ko : e.ko, List.of(), List.of(), -1,
                    t, t, List.of(t), List.of(), t);
        }
        List<String> syl = List.copyOf(en.stressSyllables);
        List<String> contour = new ArrayList<>();
        for (int i = 0; i < syl.size(); i++) contour.add(i == en.primaryStressIndex ? "H" : "L");
        return new ChallengePrompt(e.id, e.category, "en", "word", en.word,
                en.ipa != null && !en.ipa.isBlank() ? en.ipa : null, e.ko, syl, contour, -1,
                en.word, en.word, List.of(en.word), List.of(), en.word);
    }

    private static boolean differs(String a, String b) {
        return b != null && !b.isBlank() && !b.equals(a);
    }
}
