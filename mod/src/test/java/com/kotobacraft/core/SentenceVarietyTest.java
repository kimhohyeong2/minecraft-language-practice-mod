package com.kotobacraft.core;

import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.LexiconLoader;
import com.kotobacraft.core.lexicon.PromptBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SentenceVarietyTest {
    @Test
    void listAndLegacySurviveRoundTripWithoutDuplicatingChoices() {
        var entries = LexiconLoader.parse("""
                [{"id":"tea","ja":{"kana":"おちゃ",
                  "sentences":[null,{"kana":" "},{"kanji":"お茶を飲む","kana":"おちゃをのむ","contour":null,"ko":"차를 마신다"}],
                  "sentence":{"kana":"おちゃがすき"}}}]
                """);
        var e = LexiconLoader.parse(LexiconLoader.toJson(entries)).getFirst();
        assertEquals(List.of("おちゃをのむ", "おちゃがすき"),
                e.ja.phraseChoices().stream().map(s -> s.kana).toList());
        var preview = PromptBuilder.japanese(e, true);
        assertEquals("お茶を飲む", preview.ttsText());
        assertEquals("おちゃをのむ", preview.expectedKana());
        assertEquals("차를 마신다", preview.meaningKo());
        assertTrue(preview.morae().isEmpty());
        assertTrue(preview.contour().isEmpty());
    }

    @Test
    void rollPicksStartingPhraseAndHistoryRotatesSharedTemplatesAcrossWords() {
        String entry = """
                [{"id":"tea","ja":{"kana":"おちゃ","sentences":[
                  {"kana":"おちゃはいくらですか"},{"kana":"おちゃはいかがですか"},{"kana":"おちゃはありますか"}]}}]
                """;
        var tea = LexiconLoader.parse(entry).getFirst();
        var water = LexiconLoader.parse(entry.replace("おちゃ", "みず")).getFirst();
        assertEquals("おちゃはありますか", challenge(tea, .9).expectedKana());
        assertEquals("みずはいくらですか", challenge(water, .9).expectedKana());
        assertEquals("おちゃはいくらですか", PromptBuilder.japanese(tea, true).expectedKana());
        assertEquals("おちゃはいかがですか", challenge(tea, .9).expectedKana());
        assertEquals("みずはありますか", challenge(water, .9).expectedKana());
    }

    @Test
    void missingValidSentenceFallsBackToWord() {
        var e = LexiconLoader.parse("""
                [{"id":"tea","ja":{"kana":"おちゃ","sentences":null,"sentence":{"kana":""}}}]
                """).getFirst();
        assertEquals("word", challenge(e, 0).mode());
    }

    private static ChallengePrompt challenge(LexiconEntry entry, double roll) {
        return PromptBuilder.build(entry, ChallengeKind.PICKUP, 2, new KotobaConfig(), roll);
    }
}
