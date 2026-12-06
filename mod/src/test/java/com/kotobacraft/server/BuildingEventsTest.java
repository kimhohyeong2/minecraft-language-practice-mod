package com.kotobacraft.server;

import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.LexiconLoader;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** B1: lexicon_building.json (glossed building phrases) and BuildingEvents' pure trigger helpers. */
class BuildingEventsTest {
    /** Every phrase id BuildingEvents can start. */
    private static final List<String> TRIGGERED = List.of(
            "akai", "aoi", "shiroi", "kuroi", "midori", "kiiroi",
            "ookii", "chiisai", "takai", "hikui", "marui", "shikakui",
            "ue", "shita", "migi", "hidari", "mae", "ushiro", "tonari", "mannaka",
            "ie_wo_tateyou", "yane_wo_tsukurou", "mado_wo_tsukeyou", "doa_wa_doko_ni_shiyou", "doa",
            "koko_ni_kaidan_wo_okou", "mou_sukoshi_takaku_shiyou", "dekita_kirei_da_ne");
    private static final Set<String> POS = Set.of("noun", "verb", "adj", "particle", "aux", "adverb", "pronoun", "interj", "other");
    private static final String STRIP = "[、。！？!?…\\s]";

    private static void checkGloss(String id, String kanji, String kana, List<LexiconEntry.Gloss> gloss) {
        assertNotNull(gloss, id + " gloss");
        StringBuilder t = new StringBuilder(), r = new StringBuilder();
        for (var g : gloss) {
            assertTrue(POS.contains(g.pos), id + " pos " + g.pos);
            assertNotNull(g.ko, id + " ko");
            t.append(g.t);
            r.append(g.r);
        }
        assertEquals(kanji.replaceAll(STRIP, ""), t.toString().replaceAll(STRIP, ""), id);
        assertEquals(kana, r.toString().replaceAll(STRIP, ""), id);
        assertTrue(kana.matches("[ぁ-ゖー]+"), id + " kana " + kana);
    }

    @Test
    void everyBuildingPhraseLoadsWithGloss() throws Exception {
        Path file = Path.of(getClass().getResource("/assets/kotobacraft/data/lexicon_building.json").toURI());
        var report = LexiconLoader.load(List.of(file));
        for (String id : TRIGGERED) {
            LexiconEntry e = report.lexicon().get(BuildingEvents.PREFIX + id);
            assertNotNull(e, id);
            assertEquals("event", e.category, id);
            assertNotNull(e.ko, id);
            checkGloss(id, e.ja.kanji, e.ja.kana, e.ja.gloss);
            List<LexiconEntry.JaSentence> choices = new ArrayList<>(e.ja.phraseChoices());
            assertFalse(choices.isEmpty(), id + " has a sentence");
            for (var s : choices) {
                assertNotNull(s.ko, id);
                checkGloss(id + " / " + s.kanji, s.kanji, s.kana, s.gloss);
            }
        }
    }

    @Test
    void shapesAndColors() {
        assertEquals("door", BuildingEvents.shapeKind("oak_door"));
        assertNull(BuildingEvents.shapeKind("oak_trapdoor"));
        assertEquals("window", BuildingEvents.shapeKind("glass_pane"));
        assertEquals("window", BuildingEvents.shapeKind("red_stained_glass_pane"));
        assertEquals("stairs", BuildingEvents.shapeKind("stone_brick_stairs"));
        assertEquals("slab", BuildingEvents.shapeKind("oak_slab"));
        assertNull(BuildingEvents.shapeKind("stone"));

        assertEquals("akai", BuildingEvents.colorPhrase("red_wool"));
        assertEquals("aoi", BuildingEvents.colorPhrase("blue_concrete"));
        assertNull(BuildingEvents.colorPhrase("light_blue_concrete"));
        assertEquals("shiroi", BuildingEvents.colorPhrase("white_terracotta"));
        assertEquals("kuroi", BuildingEvents.colorPhrase("black_stained_glass"));
        assertEquals("midori", BuildingEvents.colorPhrase("green_concrete_powder"));
        assertEquals("kiiroi", BuildingEvents.colorPhrase("yellow_glazed_terracotta"));
        assertNull(BuildingEvents.colorPhrase("red_sandstone"));
        assertNull(BuildingEvents.colorPhrase("red_nether_bricks"));
        assertNull(BuildingEvents.colorPhrase("terracotta"));
    }

    @Test
    void relativePositions() {
        // Looking south (+z): right hand is west (-x).
        assertEquals("ue", BuildingEvents.relativePhrase(0, 1.0, 2, 0, 1));
        assertEquals("shita", BuildingEvents.relativePhrase(0, -3.0, 1, 0, 1));
        assertEquals("mae", BuildingEvents.relativePhrase(0, -1, 3, 0, 1));
        assertEquals("ushiro", BuildingEvents.relativePhrase(0, -1, -3, 0, 1));
        assertEquals("migi", BuildingEvents.relativePhrase(-3, -1, 0.5, 0, 1));
        assertEquals("hidari", BuildingEvents.relativePhrase(3, -1, 0.5, 0, 1));
        assertNull(BuildingEvents.relativePhrase(0.1, -1, 0.1, 0, 1));
        assertNull(BuildingEvents.relativePhrase(2, -1, 2, 0, 0));
    }

    @Test
    void finishedBuildPhrases() {
        assertEquals(List.of("chiisai", "dekita_kirei_da_ne"), BuildingEvents.donePhrases(10, 3));
        assertEquals(List.of("hikui", "dekita_kirei_da_ne"), BuildingEvents.donePhrases(40, 2));
        assertEquals(List.of("dekita_kirei_da_ne"), BuildingEvents.donePhrases(40, 0));
        assertEquals(List.of("dekita_kirei_da_ne"), BuildingEvents.donePhrases(80, 12));
    }
}
