package com.kotobacraft.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.PromptBuilder;
import com.kotobacraft.network.KotobaPayloads.ChallengeResult;
import io.netty.buffer.Unpooled;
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
        e.en.ipa = "/ˈæp.əl/";
        assertEquals("apple — 사과", PromptBuilder.english(e, false).answerText());
        assertEquals("apple — 사과", Msg.answerText(e, false));
        e.en.sentence = new LexiconEntry.EnSentence();
        e.en.sentence.text = "eat an apple";
        e.en.sentence.ko = "사과를 먹는다";
        assertEquals("eat an apple — 사과를 먹는다", Msg.answerText(e, true));
    }

    @Test
    void selectedPhraseSurvivesPacketAndTakesPriorityOverServerAnswer() {
        var e = ja("林檎", "林檎", "りんご", "사과");
        var s = new LexiconEntry.JaSentence();
        s.kanji = "林檎をください";
        s.kana = "りんごをください";
        s.ko = "사과를 주세요";
        e.ja.sentences.add(s);
        String shown = PromptBuilder.japanese(e, true).answerText();
        assertEquals("林檎をください (りんごをください) — 사과를 주세요", shown);
        assertEquals("정답: " + shown, Msg.answer(e, true, "").getString());
        e.ja.sentence = new LexiconEntry.JaSentence();
        e.ja.sentence.kana = "りんごをたべる";
        var result = new ChallengeResult(2L, "FAIL", 0f, 0f, 0f, true, shown);
        var buf = Unpooled.buffer();
        try {
            ChallengeResult.CODEC.encode(buf, result);
            var decoded = ChallengeResult.CODEC.decode(buf);
            assertEquals(result, decoded);
            assertEquals("정답: " + shown, Msg.answer(e, true, decoded.shown()).getString());
        } finally {
            buf.release();
        }
    }

    @Test
    void stripsFormattingBeforeCheckingLengthAndFallback() {
        var e = ja("林檎", "林檎", "りんご", "사과");
        assertEquals("정답: 林檎 (りんご) — 사과", Msg.answer(e, false, "§a §r").getString());
        assertEquals("정답: " + "茶".repeat(160), Msg.answer(null, true, "§A" + "茶".repeat(161)).getString());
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
