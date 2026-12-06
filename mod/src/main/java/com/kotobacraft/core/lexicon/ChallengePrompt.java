package com.kotobacraft.core.lexicon;

import java.util.List;

/**
 * What the player must say for one challenge, already resolved for language / word-vs-phrase.
 *
 * @param headline   big text (kanji, katakana, or English)
 * @param furigana   reading shown above the headline (kana / IPA), or null when identical
 * @param morae      mora (JA) or syllable (EN) labels for the pitch diagram
 * @param contour    "L"/"H" per mora; empty when unknown
 * @param accentNucleus -1 = English / unspecified
 * @param gloss      token breakdown of the headline (JA only); empty when unavailable. Client-side only, never sent.
 */
public record ChallengePrompt(
        String targetId,
        String category,
        String language,
        String mode,
        String headline,
        String furigana,
        String meaningKo,
        List<String> morae,
        List<String> contour,
        int accentNucleus,
        String expectedText,
        String expectedKana,
        List<String> aliases,
        List<String> carrierPhrases,
        String ttsText,
        List<LexiconEntry.Gloss> gloss) {

    public ChallengePrompt {
        gloss = gloss == null ? List.of() : List.copyOf(gloss);
    }

    /** Backward-compatible constructor (no gloss). */
    public ChallengePrompt(String targetId, String category, String language, String mode, String headline,
                           String furigana, String meaningKo, List<String> morae, List<String> contour,
                           int accentNucleus, String expectedText, String expectedKana, List<String> aliases,
                           List<String> carrierPhrases, String ttsText) {
        this(targetId, category, language, mode, headline, furigana, meaningKo, morae, contour, accentNucleus,
                expectedText, expectedKana, aliases, carrierPhrases, ttsText, List.of());
    }

    public boolean hasGloss() {
        return !gloss.isEmpty();
    }

    public boolean isJapanese() {
        return "ja".equals(language);
    }

    public boolean isPhrase() {
        return "phrase".equals(mode);
    }

    public String answerText() {
        String text = headline;
        if (isJapanese() && furigana != null && !furigana.isBlank() && !furigana.equals(headline)) {
            text += " (" + furigana + ")";
        }
        return meaningKo == null || meaningKo.isBlank() ? text : text + " — " + meaningKo;
    }

    /** Index (0-based) of the mora after which pitch drops (the accent kernel ┐), or -1 if none. */
    public int dropAfterIndex() {
        for (int i = 0; i + 1 < contour.size(); i++) {
            if ("H".equals(contour.get(i)) && "L".equals(contour.get(i + 1))) return i;
        }
        return -1;
    }
}
