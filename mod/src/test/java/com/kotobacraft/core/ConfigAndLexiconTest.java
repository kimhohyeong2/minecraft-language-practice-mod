package com.kotobacraft.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kotobacraft.core.challenge.ChallengeKind;
import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.config.Options;
import com.kotobacraft.core.config.Strictness;
import com.kotobacraft.core.lexicon.ChallengePrompt;
import com.kotobacraft.core.lexicon.Lexicon;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.lexicon.LexiconLoader;
import com.kotobacraft.core.lexicon.PromptBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class ConfigAndLexiconTest {
    // Lexicon example copied verbatim from CONTRACTS.md §4.
    public static final String CONTRACT_LEXICON = """
            {"version":1,"entries":[{"id":"minecraft:apple","category":"food","ko":"사과",
             "ja":{"kanji":"林檎","display":"りんご","kana":"りんご","morae":["り","ん","ご"],"accent_nucleus":0,
                   "contour":["L","H","H"],"aliases":["りんご","リンゴ","林檎"],"carrier_phrases":["りんごです","りんごをひろう"],
                   "sentence":{"kanji":"りんごを 食べる","kana":"りんごをたべる","morae":["り","ん","ご","を","た","べ","る"],
                               "contour":["L","H","H","H","L","H","L"],"ko":"사과를 먹는다"}},
             "en":{"word":"apple","ipa":"/ˈæp.əl/","stress_syllables":["AP","ple"],"primary_stress_index":0,
                   "sentence":{"text":"eat an apple","ko":"사과를 먹는다"}}}]}""";

    @Test
    void configDefaultsAndWireNames() {
        KotobaConfig c = new KotobaConfig();
        JsonObject o = JsonParser.parseString(c.toJson()).getAsJsonObject();
        assertEquals("balanced", o.get("strictness").getAsString());
        assertEquals("ja_only", o.get("languageMix").getAsString());
        assertEquals("auto_phrase", o.get("learningMode").getAsString());
        assertEquals("vad", o.get("micMode").getAsString());
        assertEquals("vanish", o.get("enchantedProtectMode").getAsString());
        assertEquals(0.78, o.get("phonemeThreshold").getAsDouble(), 1e-9);
        assertEquals(0.35, o.get("pitchWeight").getAsDouble(), 1e-9);
        assertEquals("http://127.0.0.1:28765", o.get("sidecarUrl").getAsString());
    }

    @Test
    void configRoundTripAndPresets() {
        KotobaConfig c = new KotobaConfig();
        c.applyPreset(Strictness.STRICT);
        c.languageMix = Options.LanguageMix.JA_80_EN_20;
        c.micMode = Options.MicMode.SIDECAR_FALLBACK;
        c.enchantedProtectMode = Options.ProtectMode.SEAL;
        c.cooldownScale = 2.5;
        KotobaConfig back = KotobaConfig.fromJson(c.toJson());
        assertEquals(Strictness.STRICT, back.strictness);
        assertEquals(0.88, back.phonemeThreshold, 1e-9);
        assertEquals(0.45, back.pitchWeight, 1e-9);
        assertEquals(10, back.timeLimitSec);
        assertEquals(Options.LanguageMix.JA_80_EN_20, back.languageMix);
        assertEquals(Options.MicMode.SIDECAR_FALLBACK, back.micMode);
        assertEquals(Options.ProtectMode.SEAL, back.enchantedProtectMode);
        assertEquals(2.5, back.cooldownScale, 1e-9);
        assertEquals(Options.LearningMode.AUTO_PHRASE, back.learningMode);
        c.applyPreset(Strictness.MASTER);
        assertEquals(Options.LearningMode.PHRASE, c.effectiveLearningMode(), "master implies phrase mode");
    }

    @Test
    void configSanitizesAndToleratesPartialJson() {
        KotobaConfig c = KotobaConfig.fromJson("{\"strictness\":\"lenient\",\"cooldownScale\":-3,\"timeLimitSec\":999,\"phonemeThreshold\":7,\"micMode\":\"bogus\"}");
        assertEquals(Strictness.LENIENT, c.strictness);
        assertEquals(0.1, c.cooldownScale, 1e-9);
        assertEquals(60, c.timeLimitSec);
        assertEquals(1.0, c.phonemeThreshold, 1e-9);
        assertEquals(Options.MicMode.VAD, c.micMode, "unknown enum -> default");
        assertFalse(c.sidecarCommand.isEmpty());
    }

    @Test
    void configFileLoadSave(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("config/kotobacraft.json");
        KotobaConfig created = KotobaConfig.load(f);
        assertTrue(Files.exists(f), "defaults written on first load");
        created.cooldownScale = 3.0;
        created.save(f);
        assertEquals(3.0, KotobaConfig.load(f).cooldownScale, 1e-9);
        Files.writeString(f, "{ not json");
        KotobaConfig recovered = KotobaConfig.load(f);
        assertEquals(1.0, recovered.cooldownScale, 1e-9);
        assertTrue(Files.exists(dir.resolve("config/kotobacraft.json.broken")));
    }

    @Test
    void parsesContractLexiconAndRoundTrips() {
        List<LexiconEntry> list = LexiconLoader.parse(CONTRACT_LEXICON);
        assertEquals(1, list.size());
        LexiconEntry e = list.get(0);
        assertEquals("minecraft:apple", e.id);
        assertEquals(0, e.ja.accentNucleus);
        assertEquals(List.of("り", "ん", "ご"), e.ja.morae);
        assertEquals(List.of("L", "H", "H"), e.ja.contour);
        assertEquals(List.of("りんごです", "りんごをひろう"), e.ja.carrierPhrases);
        assertEquals(List.of("AP", "ple"), e.en.stressSyllables);
        assertEquals(0, e.en.primaryStressIndex);
        assertEquals("りんごをたべる", e.ja.sentence.kana);
        String json = LexiconLoader.toJson(list);
        assertTrue(json.contains("\"accent_nucleus\":0"), json);
        assertTrue(json.contains("\"carrier_phrases\""));
        assertEquals(e.ja.sentence.contour, LexiconLoader.parse(json).get(0).ja.sentence.contour);
    }

    @Test
    void embeddedSeedLexiconIsConsistent() throws Exception {
        List<LexiconEntry> seed = LexiconLoader.readEmbedded();
        assertTrue(seed.size() >= 50, "seed has " + seed.size());
        for (LexiconEntry e : seed) {
            assertTrue(e.hasJa(), e.id);
            assertEquals(e.ja.morae.size(), e.ja.contour.size(), "morae/contour length " + e.id);
            assertNotNull(e.ja.sentence, e.id);
            assertEquals(e.ja.sentence.morae.size(), e.ja.sentence.contour.size(), "sentence length " + e.id);
            assertEquals(String.join("", e.ja.morae), e.ja.kana, "morae join to kana " + e.id);
            assertTrue(e.hasEn(), e.id);
        }
        LexiconEntry apple = seed.stream().filter(x -> x.id.equals("minecraft:apple")).findFirst().orElseThrow();
        assertEquals(List.of("L", "H", "H", "H", "L", "H", "L"), apple.ja.sentence.contour, "matches CONTRACTS.md example");
        assertTrue(seed.stream().anyMatch(x -> x.id.equals("minecraft:creeper") && x.category.equals("mob")));
        assertTrue(seed.stream().anyMatch(x -> x.id.equals("kotobacraft:event/haggle")));
    }

    @Test
    void externalLexiconOverridesEmbedded(@TempDir Path dir) throws Exception {
        Path ext = dir.resolve("lexicon_ja_en.json");
        Files.writeString(ext, CONTRACT_LEXICON.replace("\"ko\":\"사과\"", "\"ko\":\"사과(외부)\"")
                .replace("minecraft:apple\",\"category\":\"food\"", "minecraft:apple\",\"category\":\"food\""));
        LexiconLoader.LoadReport r = LexiconLoader.load(List.of(ext, dir.resolve("missing.json")));
        assertTrue(r.warnings().isEmpty(), r.warnings().toString());
        assertEquals(1, r.external());
        Lexicon lex = r.lexicon();
        assertEquals("사과(외부)", lex.get("minecraft:apple").ko);
        assertTrue(lex.size() >= r.embedded());
        assertFalse(lex.search("りんご").isEmpty());
        assertFalse(lex.search("APPLE").isEmpty());
        assertFalse(lex.search("사과").isEmpty());

        Path broken = dir.resolve("broken.json");
        Files.writeString(broken, "{oops");
        assertEquals(1, LexiconLoader.load(List.of(broken)).warnings().size(), "broken external file is reported, not fatal");
    }

    @Test
    void promptBuilderChoosesLanguageAndForm() {
        LexiconEntry apple = LexiconLoader.parse(CONTRACT_LEXICON).get(0);
        KotobaConfig cfg = new KotobaConfig();
        ChallengePrompt w = PromptBuilder.build(apple, ChallengeKind.PICKUP, 0, cfg, 0.5);
        assertEquals("ja", w.language());
        assertEquals("word", w.mode());
        assertEquals("林檎", w.headline());
        assertEquals("りんご", w.furigana());
        assertEquals(-1, w.dropAfterIndex(), "heiban has no drop");

        ChallengePrompt p = PromptBuilder.build(apple, ChallengeKind.REFRESHER, 2, cfg, 0.5);
        assertEquals("phrase", p.mode(), "auto_phrase upgrades at Lv.2");
        assertEquals("りんごをたべる", p.expectedKana());
        assertEquals(3, p.dropAfterIndex(), "drop after を before た");

        cfg.languageMix = Options.LanguageMix.JA_80_EN_20;
        assertEquals("ja", PromptBuilder.build(apple, ChallengeKind.PICKUP, 0, cfg, 0.79).language());
        assertEquals("en", PromptBuilder.build(apple, ChallengeKind.PICKUP, 0, cfg, 0.81).language());
        cfg.languageMix = Options.LanguageMix.EN_ONLY;
        ChallengePrompt en = PromptBuilder.build(apple, ChallengeKind.PICKUP, 0, cfg, 0.0);
        assertEquals("apple", en.expectedText());
        assertEquals(List.of("H", "L"), en.contour(), "stress on AP");
        assertEquals(-1, en.accentNucleus());

        cfg.languageMix = Options.LanguageMix.JA_ONLY;
        cfg.learningMode = Options.LearningMode.WORD;
        assertEquals("phrase", PromptBuilder.build(apple, ChallengeKind.SHOUT, 0, cfg, 0).mode(), "events always use phrases");
    }

    @Test
    void embeddedLexiconMatchesProjectData() throws Exception {
        String root = System.getProperty("kotobacraft.projectRoot");
        Path canonical = root == null ? null : Path.of(root, "data", "lexicon_ja_en.json");
        org.junit.jupiter.api.Assumptions.assumeTrue(canonical != null && Files.isRegularFile(canonical), "no ../data lexicon");
        byte[] embedded;
        try (var in = LexiconLoader.class.getResourceAsStream(LexiconLoader.EMBEDDED_PATH)) {
            assertNotNull(in, "embedded lexicon missing from the jar resources");
            embedded = in.readAllBytes();
        }
        assertArrayEquals(Files.readAllBytes(canonical), embedded, "jar lexicon differs from data/lexicon_ja_en.json");
        Lexicon lex = LexiconLoader.load(List.of()).lexicon();
        assertTrue(lex.size() >= 150, "embedded lexicon too small: " + lex.size());
        assertTrue(lex.contains("minecraft:diamond") && lex.contains("minecraft:cod"));
    }
}
