package com.kotobacraft.core.lexicon;

import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Options.LearningMode;

import java.util.ArrayList;
import java.util.List;

/** Chooses language and form from the roll, mastery, and recent Japanese phrase history. */
public final class PromptBuilder {
    private static final List<String> recentTemplates = new ArrayList<>(6);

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
        // Verb/adjective cards: dictionary form while new, an example sentence from Lv.2.
        if (WordCards.isCard(e.id)) wantPhrase = masteryLevel >= 2;
        if (!ja) return english(e, wantPhrase);
        double phraseRoll = e.hasEn() ? roll / cfg.languageMix.japaneseRatio : roll;
        return japanese(e, wantPhrase ? chooseSentence(e.ja, phraseRoll) : null);
    }

    /** Stable preview for the Kotoba Book. */
    public static ChallengePrompt japanese(LexiconEntry e, boolean phrase) {
        List<LexiconEntry.JaSentence> choices = phrase ? e.ja.phraseChoices() : List.of();
        return japanese(e, choices.isEmpty() ? null : choices.getFirst());
    }

    private static synchronized LexiconEntry.JaSentence chooseSentence(LexiconEntry.Ja j, double roll) {
        var choices = j.phraseChoices();
        if (choices.isEmpty()) return null;
        int start = Math.clamp((int) (roll * choices.size()), 0, choices.size() - 1);
        int oldest = -1;
        String chosenKey = null;
        LexiconEntry.JaSentence chosen = null;
        for (int i = 0; i < choices.size(); i++) {
            var s = choices.get((start + i) % choices.size());
            String key = s.kana.startsWith(j.kana) ? "〜" + s.kana.substring(j.kana.length()) : s.kana;
            int age = recentTemplates.indexOf(key); // Newest first; -1 means unseen.
            if (age < 0 || age > oldest) {
                chosen = s;
                chosenKey = key;
                oldest = age;
                if (age < 0) break;
            }
        }
        if (recentTemplates.size() == 6) recentTemplates.removeLast();
        recentTemplates.addFirst(chosenKey);
        return chosen;
    }

    private static ChallengePrompt japanese(LexiconEntry e, LexiconEntry.JaSentence s) {
        LexiconEntry.Ja j = e.ja;
        if (s != null) {
            String headline = s.kanji != null ? s.kanji : s.kana;
            return new ChallengePrompt(e.id, e.category, "ja", "phrase", headline,
                    differs(headline, s.kana) ? s.kana : null,
                    s.ko != null ? s.ko : e.ko,
                    List.copyOf(s.morae), List.copyOf(s.contour), -1,
                    headline.replace(" ", "").replace("　", ""), s.kana,
                    List.of(s.kana), List.of(), headline, s.gloss);
        }
        String headline = e.jaHeadline();
        String reading = j.kana;
        return new ChallengePrompt(e.id, e.category, "ja", "word", headline,
                differs(headline, reading) ? reading : null, e.ko,
                List.copyOf(j.morae), List.copyOf(j.contour), j.accentNucleus,
                reading, j.kana, List.copyOf(j.aliases), List.copyOf(j.carrierPhrases), headline, j.gloss);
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
