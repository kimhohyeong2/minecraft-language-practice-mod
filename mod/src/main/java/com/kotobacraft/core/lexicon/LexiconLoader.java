package com.kotobacraft.core.lexicon;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kotobacraft.core.Json;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads the embedded seed lexicon ({@code assets/kotobacraft/data/lexicon_ja_en.json}) and overlays any external
 * lexicon files (e.g. {@code kotoba-craft/data/lexicon_ja_en.json} maintained by the data pipeline). External entries
 * override embedded ones with the same id, so Phase 2 lexicon sync needs no rebuild.
 */
public final class LexiconLoader {
    public static final String EMBEDDED_PATH = "/assets/kotobacraft/data/lexicon_ja_en.json";

    private LexiconLoader() {}

    public record LoadReport(Lexicon lexicon, int embedded, int external, List<String> warnings) {}

    public static List<LexiconEntry> parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        JsonArray arr;
        if (root.isJsonArray()) arr = root.getAsJsonArray();
        else if (root.isJsonObject() && root.getAsJsonObject().has("entries")) arr = root.getAsJsonObject().getAsJsonArray("entries");
        else throw new IllegalArgumentException("lexicon JSON must be {\"entries\": [...]} or an array");
        List<LexiconEntry> out = new ArrayList<>();
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            LexiconEntry e = Json.SNAKE.fromJson(el, LexiconEntry.class);
            if (e == null) continue;
            e.normalize();
            if (e.isValid()) out.add(e);
        }
        return out;
    }

    public static String toJson(List<LexiconEntry> entries) {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("entries", Json.SNAKE.toJsonTree(entries));
        return Json.SNAKE.toJson(root);
    }

    public static List<LexiconEntry> readEmbedded() throws IOException {
        try (InputStream in = LexiconLoader.class.getResourceAsStream(EMBEDDED_PATH)) {
            if (in == null) throw new IOException("embedded lexicon missing: " + EMBEDDED_PATH);
            try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return parse(readAll(r));
            }
        }
    }

    /** Embedded seed + every existing external file in order (later wins). Never throws. */
    public static LoadReport load(List<Path> externalFiles) {
        Map<String, LexiconEntry> map = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        int embedded = 0;
        int external = 0;
        StringBuilder source = new StringBuilder("embedded");
        try {
            for (LexiconEntry e : readEmbedded()) {
                map.put(e.id, e);
                embedded++;
            }
        } catch (Exception ex) {
            warnings.add("embedded lexicon: " + ex.getMessage());
        }
        if (externalFiles != null) {
            for (Path p : externalFiles) {
                if (p == null || !Files.isRegularFile(p)) continue;
                try {
                    List<LexiconEntry> list = parse(Files.readString(p, StandardCharsets.UTF_8));
                    for (LexiconEntry e : list) map.put(e.id, e);
                    external += list.size();
                    source.append(" + ").append(p);
                } catch (Exception ex) {
                    warnings.add(p + ": " + ex.getMessage());
                }
            }
        }
        return new LoadReport(new Lexicon(map, source.toString()), embedded, external, warnings);
    }

    private static String readAll(Reader r) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = r.read(buf)) >= 0) sb.append(buf, 0, n);
        return sb.toString();
    }
}
