package com.kotobacraft.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kotobacraft.core.lexicon.LexiconEntry;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class MsgAnswerTest {

    private static LexiconEntry ja(String kanji, String display, String kana, String ko) {
        LexiconEntry e = new LexiconEntry();
        e.id = "minecraft:test";
        e.ko = ko;
        e.ja = new LexiconEntry.Ja();
        e.ja.kanji = kanji;
        e.ja.display = display;
        e.ja.kana = kana;
        return e;
    }

    @Test
    void wordAnswerShowsKanjiKanaAndKorean() {
        LexiconEntry e = ja("林檎", "林檎", "りんご", "사과");
        assertEquals("林檎 (りんご) — 사과", Msg.answerText(e, false));
    }

    @Test
    void kanaOmittedWhenHeadlineEqualsKana() {
        LexiconEntry e = ja(null, "りんご", "りんご", "사과");
        assertEquals("りんご — 사과", Msg.answerText(e, false));
    }

    @Test
    void phraseVariantUsesSentenceAndSentenceKorean() {
        LexiconEntry e = ja("林檎", "林檎", "りんご", "사과");
        e.ja.sentence = new LexiconEntry.JaSentence();
        e.ja.sentence.kanji = "りんごを 食べる";
        e.ja.sentence.kana = "りんごをたべる";
        e.ja.sentence.ko = "사과를 먹는다";
        assertEquals("りんごを 食べる (りんごをたべる) — 사과를 먹는다", Msg.answerText(e, true));
        // phrase=false still shows the single word
        assertEquals("林檎 (りんご) — 사과", Msg.answerText(e, false));
    }

    @Test
    void phraseWithoutSentenceFallsBackToWord() {
        LexiconEntry e = ja("林檎", "林檎", "りんご", "사과");
        assertEquals(Msg.answerText(e, false), Msg.answerText(e, true));
    }

    @Test
    void englishAndNullCases() {
        assertNull(Msg.answerText(null, false));
        LexiconEntry e = new LexiconEntry();
        e.ko = "사과";
        assertNull(Msg.answerText(e, false));
        e.en = new LexiconEntry.En();
        e.en.word = "apple";
        assertEquals("apple — 사과", Msg.answerText(e, false));
        e.en.sentence = new LexiconEntry.EnSentence();
        e.en.sentence.text = "eat an apple";
        e.en.sentence.ko = "사과를 먹는다";
        assertEquals("eat an apple — 사과를 먹는다", Msg.answerText(e, true));
    }

    @Test
    void readingOverridesJsonIsValidHiragana() throws Exception {
        try (InputStream in = MsgAnswerTest.class.getResourceAsStream("/assets/kotobacraft/reading_overrides.json")) {
            assertNotNull(in, "reading_overrides.json missing from classpath");
            JsonElement root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            assertTrue(root.isJsonObject());
            JsonObject o = root.getAsJsonObject();
            assertFalse(o.isEmpty());
            for (Map.Entry<String, JsonElement> en : o.entrySet()) {
                assertFalse(en.getKey().isBlank(), "blank key");
                assertTrue(en.getValue().isJsonPrimitive() && en.getValue().getAsJsonPrimitive().isString(), en.getKey());
                String v = en.getValue().getAsString();
                assertFalse(v.isEmpty(), en.getKey());
                assertTrue(v.matches("[\\u3041-\\u3096ー]+"), en.getKey() + " -> " + v);
            }
            assertEquals("ひらいしん", o.get("避雷針").getAsString());
        }
    }
}
