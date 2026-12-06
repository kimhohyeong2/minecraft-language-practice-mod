package com.kotobacraft.core;

import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.LexiconLoader;
import com.kotobacraft.core.lexicon.PromptBuilder;
import com.kotobacraft.core.lexicon.WordCards;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class WordCardsTest {
    private static final String FIXTURE = """
            [{"id":"minecraft:minecart","ko":"광차","ja":{"kanji":"トロッコ","kana":"とろっこ","sentences":[
               {"kanji":"トロッコが止まっちゃった！","kana":"とろっこがとまっちゃった","ko":"광차가 멈춰 버렸어!","gloss":[
                 {"t":"トロッコ","r":"とろっこ","ko":"광차","pos":"noun"},
                 {"t":"が","r":"が","ko":"이/가","pos":"particle"},
                 {"t":"止まっちゃった","r":"とまっちゃった","ko":"멈춰 버렸다","pos":"verb",
                  "base":"止まる","base_r":"とまる","base_ko":"멈추다","note":"〜ちゃった = 〜해 버렸다"}]},
               {"kanji":"トロッコは速い","kana":"とろっこははやい","ko":"광차는 빠르다","gloss":[
                 {"t":"トロッコ","r":"とろっこ","ko":"광차","pos":"noun"},
                 {"t":"は","r":"は","ko":"은/는","pos":"particle"},
                 {"t":"速い","r":"はやい","ko":"빠르다","pos":"adj","base":"速い","base_r":"はやい","base_ko":"빠르다"}]}]}},
             {"id":"kotoba:phrase/tomatte","ko":"멈춰!","category":"event","ja":{"kanji":"止まって！","kana":"とまって",
               "gloss":[{"t":"止まって","r":"とまって","ko":"멈춰","pos":"verb","base":"止まる","base_r":"とまる","base_ko":"멈추다"}],
               "sentences":[{"kanji":"ちょっと止まって","kana":"ちょっととまって","ko":"잠깐 멈춰","gloss":[
                 {"t":"ちょっと","r":"ちょっと","ko":"잠깐","pos":"adverb"},
                 {"t":"止まって","r":"とまって","ko":"멈춰","pos":"verb","base":"止まる","base_r":"とまる","base_ko":"멈추다"}]}]}}]
            """;

    @Test
    void generatesOneCardPerBaseWithExamples() {
        List<LexiconEntry> entries = LexiconLoader.parse(FIXTURE);
        Map<String, LexiconEntry> cards = WordCards.generate(entries);
        assertEquals(List.of("kotoba:verb/とまる", "kotoba:adj/はやい"), List.copyOf(cards.keySet()));

        LexiconEntry verb = cards.get("kotoba:verb/とまる");
        assertEquals("verb", verb.category);
        assertEquals("止まる", verb.ja.kanji);
        assertEquals("とまる", verb.ja.kana);
        assertEquals("멈추다", verb.ko);
        assertEquals("minecraft:writable_book", verb.icon);
        assertEquals(List.of("と", "ま", "る"), verb.ja.morae);
        assertEquals(List.of("とろっこがとまっちゃった", "ちょっととまって", "とまって"),
                verb.ja.sentences.stream().map(s -> s.kana).toList());
        assertNotNull(verb.ja.sentences.getFirst().gloss);
        assertTrue(verb.isValid());

        LexiconEntry adj = cards.get("kotoba:adj/はやい");
        assertEquals("adj", adj.category);
        assertEquals(1, adj.ja.sentences.size());
        assertEquals("トロッコは速い", adj.ja.sentences.getFirst().kanji);
    }

    @Test
    void cardsShownAndPromptForm() {
        List<LexiconEntry> entries = LexiconLoader.parse(FIXTURE);
        LexiconEntry cart = entries.getFirst();
        assertEquals(List.of("kotoba:verb/とまる"),
                WordCards.cardIdsShown(cart, true, "トロッコが止まっちゃった！ (とろっこがとまっちゃった) — 광차가 멈춰 버렸어!"));
        assertEquals(List.of(), WordCards.cardIdsShown(cart, true, ""));
        assertEquals(List.of(), WordCards.cardIdsShown(cart, false, "トロッコ"));
        assertEquals(List.of("kotoba:verb/とまる"), WordCards.cardIdsShown(entries.get(1), false, "止まって！"));

        LexiconEntry verb = WordCards.generate(entries).get("kotoba:verb/とまる");
        KotobaConfig cfg = new KotobaConfig();
        assertEquals("word", PromptBuilder.build(verb, ChallengeKind.EVERYDAY, 0, cfg, 0.1).mode());
        var phrase = PromptBuilder.build(verb, ChallengeKind.EVERYDAY, 2, cfg, 0.1);
        assertEquals("phrase", phrase.mode());
        assertTrue(phrase.hasGloss());
    }
}
