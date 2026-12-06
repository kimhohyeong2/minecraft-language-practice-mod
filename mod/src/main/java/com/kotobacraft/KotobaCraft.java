package com.kotobacraft;

import com.kotobacraft.core.config.KotobaConfig;
import com.kotobacraft.core.lexicon.Lexicon;
import com.kotobacraft.core.lexicon.LexiconLoader;
import com.kotobacraft.network.KotobaPayloads;
import com.kotobacraft.server.KotobaServer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Common (client + dedicated server) entrypoint. */
public class KotobaCraft implements ModInitializer {
    public static final String MOD_ID = "kotobacraft";
    public static final Logger LOGGER = LoggerFactory.getLogger("KotobaCraft");

    private static volatile KotobaConfig config = new KotobaConfig();
    private static volatile Lexicon lexicon = Lexicon.EMPTY;

    @Override
    public void onInitialize() {
        config = KotobaConfig.load(configPath());
        reloadLexicon();
        KotobaPayloads.register();
        KotobaServer.init();
        com.kotobacraft.server.companion.CompanionManager.init(); // companion ユキ (N1)
        LOGGER.info("KotobaCraft initialized ({} lexicon entries from {})", lexicon.size(), lexicon.source());
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("kotobacraft.json");
    }

    public static KotobaConfig config() {
        return config;
    }

    public static void setConfig(KotobaConfig c) {
        config = c.sanitize();
        config.save(configPath());
    }

    /** Adds auto-generated lessons (from the game's own ja_jp names) for items the curated lexicon lacks. */
    public static synchronized void addGenerated(java.util.Map<String, com.kotobacraft.core.lexicon.LexiconEntry> generated) {
        if (generated.isEmpty()) return;
        lexicon = lexicon.withFallback(generated);
        LOGGER.info("Lexicon: +{} auto-generated item lessons -> {} total", generated.size(), lexicon.size());
    }

    public static Lexicon lexicon() {
        return lexicon;
    }

    /** Embedded seed + {@code config/kotobacraft/lexicon_ja_en.json} + configured external project lexicon. */
    public static Lexicon reloadLexicon() {
        List<Path> ext = new ArrayList<>();
        FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow()
                .findPath("assets/kotobacraft/data/lexicon_everyday.json").ifPresent(ext::add);
        FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow()
                .findPath("assets/kotobacraft/data/lexicon_actions.json").ifPresent(ext::add);
        FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow() // B1: building phrases
                .findPath("assets/kotobacraft/data/lexicon_building.json").ifPresent(ext::add);
        ext.add(FabricLoader.getInstance().getConfigDir().resolve("kotobacraft").resolve("lexicon_ja_en.json"));
        String prop = System.getProperty("kotobacraft.lexicon");
        if (config.externalLexiconPath != null && !config.externalLexiconPath.isBlank()) ext.add(Path.of(config.externalLexiconPath));
        if (prop != null && !prop.isBlank()) ext.add(Path.of(prop));
        LexiconLoader.LoadReport report = LexiconLoader.load(ext);
        report.warnings().forEach(w -> LOGGER.warn("Lexicon: {}", w));
        lexicon = report.lexicon();
        // Verb/adjective cards from sentence glosses (hand-made entries with the same id win).
        var cards = com.kotobacraft.core.lexicon.WordCards.generate(lexicon.all());
        if (!cards.isEmpty()) lexicon = lexicon.withFallback(cards);
        // Companion conversation practice (N2): each dialogue's replies as one challenge entry.
        lexicon = lexicon.withFallback(com.kotobacraft.server.companion.CompanionDialogues.lexiconEntries());
        LOGGER.info("Lexicon loaded: {} embedded + {} external entries -> {} total", report.embedded(), report.external(), lexicon.size());
        return lexicon;
    }
}
