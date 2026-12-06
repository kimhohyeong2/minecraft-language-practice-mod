package com.kotobacraft.core;

import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.LexiconLoader;
import com.kotobacraft.core.lexicon.PromptBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GlossTest {
    private static final String ENTRY = """
            [{"id":"minecart","ko":"광차","ja":{"kanji":"トロッコ","kana":"とろっこ",
              "gloss":[{"t":"トロッコ","r":"とろっこ","ko":"광차","pos":"noun"}],
              "sentences":[{"kanji":"トロッコが止まっちゃった！","kana":"とろっこがとまっちゃった","ko":"광차가 멈춰 버렸어!",
                "gloss":[
                  {"t":"トロッコ","r":"とろっこ","ko":"광차","pos":"noun"},
                  {"t":"が","r":"が","ko":"이/가","pos":"particle"},
                  {"t":"止まっちゃった","r":"とまっちゃった","ko":"멈춰 버렸다","pos":"verb",
                   "base":"止まる","base_r":"とまる","base_ko":"멈추다","note":"〜ちゃった = 〜해 버렸다"}]}]}}]
            """;

    @Test
    void parsesGlossWithSnakeCaseBaseFields() {
        LexiconEntry e = LexiconLoader.parse(ENTRY).getFirst();
        var s = e.ja.sentences.getFirst();
        assertEquals(3, s.gloss.size());
        var verb = s.gloss.get(2);
        assertEquals("止まる", verb.base);
        assertEquals("とまる", verb.baseR);
        assertEquals("멈추다", verb.baseKo);
        assertEquals("〜ちゃった = 〜해 버렸다", verb.note);
        assertTrue(verb.isInflecting());
        assertTrue(verb.hasKanji());
        assertFalse(s.gloss.get(1).hasKanji());
        assertEquals(1, e.ja.gloss.size());
        assertEquals(List.of("止まっちゃった ← 止まる(とまる) 멈추다 · 〜ちゃった = 〜해 버렸다"),
                LexiconEntry.breakdowns(s.gloss));
        assertEquals(List.of("止まっちゃった ← 止まる 멈추다 · 〜ちゃった = 〜해 버렸다"),
                LexiconEntry.breakdowns(s.gloss, false));
        // Survives a round trip with base_r / base_ko keys.
        String json = LexiconLoader.toJson(List.of(e));
        assertTrue(json.contains("\"base_r\""), json);
        assertTrue(json.contains("\"base_ko\""), json);
        var again = LexiconLoader.parse(json).getFirst().ja.sentences.getFirst().gloss.get(2);
        assertEquals("とまる", again.baseR);
        assertEquals("멈추다", again.baseKo);
    }

    @Test
    void entriesWithoutGlossStayGlossFree() {
        LexiconEntry e = LexiconLoader.parse("""
                [{"id":"tea","ja":{"kana":"おちゃ","sentences":[{"kanji":"お茶を飲む","kana":"おちゃをのむ","gloss":[]}]}}]
                """).getFirst();
        assertNull(e.ja.gloss);
        assertNull(e.ja.sentences.getFirst().gloss);
        assertFalse(LexiconLoader.toJson(List.of(e)).contains("gloss"));
        ChallengePrompt p = PromptBuilder.japanese(e, true);
        assertFalse(p.hasGloss());
        assertTrue(p.gloss().isEmpty());
    }

    @Test
    void promptBuilderCarriesChosenSentenceGloss() {
        LexiconEntry e = LexiconLoader.parse(ENTRY).getFirst();
        ChallengePrompt phrase = PromptBuilder.japanese(e, true);
        assertEquals("phrase", phrase.mode());
        assertEquals(3, phrase.gloss().size());
        assertEquals("止まる", phrase.gloss().get(2).base);
        ChallengePrompt word = PromptBuilder.japanese(e, false);
        assertEquals(1, word.gloss().size());
        // Legacy constructor still works and has no gloss.
        var legacy = new ChallengePrompt("x", "item", "ja", "word", "林檎", "りんご", "사과", List.of(), List.of(), -1,
                "りんご", "りんご", List.of(), List.of(), "林檎");
        assertFalse(legacy.hasGloss());
    }

    @Test
    void alignGlossInsertsPunctuationAndRejectsMismatch() {
        LexiconEntry e = LexiconLoader.parse(ENTRY).getFirst();
        var s = e.ja.sentences.getFirst();
        var aligned = LexiconEntry.alignGloss(s.kanji, s.gloss);
        assertNotNull(aligned);
        assertEquals(List.of("トロッコ", "が", "止まっちゃった", "！"), aligned.stream().map(g -> g.t).toList());
        assertEquals("punct", aligned.getLast().pos);
        assertEquals(s.kanji, String.join("", aligned.stream().map(g -> g.t).toList()));
        assertNull(LexiconEntry.alignGloss("トロッコが止まった！", s.gloss));
        assertNull(LexiconEntry.alignGloss("トロッコが止まっちゃった！もう", s.gloss));
    }
}
