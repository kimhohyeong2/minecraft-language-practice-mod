package com.kotobacraft.server.companion;

import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.PromptBuilder;
import com.kotobacraft.server.companion.CompanionDialogues.Dialogue;
import com.kotobacraft.server.companion.CompanionDialogues.Line;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CompanionDialoguesTest {
    private static final String PUNCT = "、。！？!?…〜 　「」";

    private static String strip(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().filter(c -> PUNCT.indexOf(c) < 0).forEach(sb::appendCodePoint);
        return sb.toString();
    }

    private static void checkLine(String where, Line l, boolean needGloss) {
        assertNotNull(l.kanji, where);
        assertTrue(l.kana != null && l.kana.matches("[ぁ-ゖー]+"), where + " kana: " + l.kana);
        assertTrue(l.ko != null && !l.ko.isBlank(), where + " ko");
        if (!needGloss && l.gloss == null) return;
        assertNotNull(l.gloss, where + " gloss");
        StringBuilder t = new StringBuilder(), r = new StringBuilder();
        for (LexiconEntry.Gloss g : l.gloss) {
            t.append(g.t);
            r.append(g.r);
            assertTrue(Set.of("noun", "verb", "adj", "particle", "aux", "adverb", "pronoun", "interj", "other").contains(g.pos),
                    where + " pos " + g.pos);
            assertTrue(g.ko != null && !g.ko.isBlank(), where + " token ko " + g.t);
        }
        assertEquals(strip(l.kanji), t.toString(), where + " gloss t");
        assertEquals(l.kana, r.toString(), where + " gloss r");
        assertNotNull(LexiconEntry.alignGloss(l.kanji, l.gloss), where + " align");
    }

    @Test
    void dataIsCompleteAndConsistent() {
        List<Dialogue> all = CompanionDialogues.all();
        assertTrue(all.size() >= 55, "dialogues: " + all.size());
        Set<String> ids = new HashSet<>();
        Map<String, Integer> perTrigger = new HashMap<>();
        for (Dialogue d : all) {
            assertTrue(ids.add(d.id), "duplicate " + d.id);
            perTrigger.merge(d.trigger, 1, Integer::sum);
            checkLine(d.id + ".npc", d.npc, true);
            assertTrue(d.replies.size() >= 1 && d.replies.size() <= 3, d.id);
            for (int i = 0; i < d.replies.size(); i++) checkLine(d.id + ".reply" + i, d.replies.get(i), true);
            assertNotNull(d.reactOk, d.id + " react_ok");
            checkLine(d.id + ".react_ok", d.reactOk, false);
            checkLine(d.id + ".hint", CompanionDialogues.hint(d), true);
        }
        for (String t : CompanionDialogues.TRIGGERS) assertTrue(perTrigger.getOrDefault(t, 0) > 0, "no lines for " + t);
        assertTrue(perTrigger.get("talk") >= 15);
    }

    @Test
    void lexiconEntryAcceptsEveryReply() {
        Dialogue d = CompanionDialogues.byLexiconId("kotoba:companion/nani_tsukuru");
        assertNotNull(d);
        LexiconEntry e = CompanionDialogues.toEntry(d);
        assertEquals("kotoba:companion/nani_tsukuru", e.id);
        assertEquals(CompanionDialogues.CATEGORY, e.category);
        assertTrue(e.isValid());
        assertEquals("말해 보기: 「家を作ってる」 또는 「まだ秘密！」", e.ko);
        assertTrue(e.ja.aliases.containsAll(List.of("いえをつくってる", "まだひみつ", "まだ秘密")));

        KotobaConfig cfg = new KotobaConfig();
        ChallengePrompt p = PromptBuilder.build(e, ChallengeKind.COMPANION, 0, cfg, 0.3);
        assertEquals("ja", p.language());
        assertEquals("word", p.mode());
        assertEquals("家を作ってる", p.headline());
        assertEquals("いえをつくってる", p.expectedKana());
        assertTrue(p.aliases().contains("まだひみつ"));
        assertTrue(p.hasGloss());
        assertTrue(p.morae().isEmpty() && p.contour().isEmpty() && p.accentNucleus() == -1);
        assertEquals(CompanionDialogues.all().size(), CompanionDialogues.lexiconEntries().size());
    }

    @Test
    void glossSurvivesPayloadJson() {
        Dialogue d = CompanionDialogues.byTrigger("night").getFirst();
        List<LexiconEntry.Gloss> back = CompanionDialogues.parseGloss(CompanionDialogues.glossJson(d.npc));
        assertEquals(d.npc.gloss.size(), back.size());
        assertEquals(d.npc.gloss.getFirst().baseR, back.getFirst().baseR);
        assertTrue(CompanionDialogues.parseGloss("").isEmpty());
        assertTrue(CompanionDialogues.parseGloss("{bad").isEmpty());
    }

    @Test
    void pickAvoidsRecentLines() {
        List<Dialogue> talk = CompanionDialogues.byTrigger("talk");
        Map<String, Long> said = new HashMap<>();
        long now = 10_000_000L;
        Random rnd = new Random(1);
        for (Dialogue d : talk) said.put(d.id, now - 60_000L);
        assertNull(CompanionTalk.pick(said, talk, now, false, rnd), "all said recently → moments stay quiet");
        said.put(talk.get(3).id, now - 600_000L);
        assertEquals(talk.get(3).id, CompanionTalk.pick(said, talk, now, true, rnd).id, "oldest wins on interact");
        said.put(talk.get(5).id, now - CompanionTalk.SAME_LINE_MS);
        assertEquals(talk.get(5).id, CompanionTalk.pick(said, talk, now, false, rnd).id);
        assertTrue(CompanionTalk.speakDelayMs("あ") >= 1_500 && CompanionTalk.speakDelayMs("あ".repeat(80)) <= 4_500);
    }
}
