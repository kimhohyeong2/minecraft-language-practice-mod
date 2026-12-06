package com.kotobacraft.core;

import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.LexiconLoader;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** lexicon_actions.json: action phrases triggered by EverydayEvents, all with a consistent gloss. */
class ActionsLexiconTest {
    private static final List<String> TRIGGERED = List.of(
            "zombie_wo_taoshita", "skeleton_wo_taoshita", "creeper_wo_taoshita", "kumo_wo_taoshita",
            "enderman_wo_taoshita", "slime_wo_taoshita", "witch_wo_taoshita", "blaze_wo_taoshita",
            "piglin_wo_taoshita", "drowned_wo_taoshita", "phantom_wo_taoshita", "dragon_wo_taoshita",
            "yattsuketa", "zombie_ni_yarareta", "skeleton_ni_yarareta", "creeper_ni_yarareta", "yarareta",
            "onaka_ga_suita", "nani_wo_tabeyou", "gohan_wo_tabeyou", "abunai", "atsui", "kurai_kowai",
            "daiya_wo_mitsuketa", "dekita", "tsureta", "ochita_itata", "asa_da", "shuppatsu_shiyou");

    @Test
    void everyTriggeredPhraseLoadsWithGloss() throws Exception {
        Path file = Path.of(getClass().getResource("/assets/kotobacraft/data/lexicon_actions.json").toURI());
        var report = LexiconLoader.load(List.of(file));
        for (String id : TRIGGERED) {
            LexiconEntry e = report.lexicon().get("kotoba:phrase/" + id);
            assertNotNull(e, id);
            assertEquals("event", e.category, id);
            assertNotNull(e.ja.gloss, id);
            StringBuilder t = new StringBuilder(), r = new StringBuilder();
            for (var g : e.ja.gloss) {
                t.append(g.t);
                r.append(g.r);
            }
            String strip = "[、。！？!?…\\s]";
            assertEquals(e.ja.kanji.replaceAll(strip, ""), t.toString().replaceAll(strip, ""), id);
            assertEquals(e.ja.kana, r.toString().replaceAll(strip, ""), id);
            assertTrue(e.ja.kana.matches("[ぁ-ゖー]+"), id);
        }
    }
}
