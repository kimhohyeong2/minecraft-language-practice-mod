package com.kotobacraft.server.companion;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.kotobacraft.core.Json;
import com.kotobacraft.core.lexicon.LexiconEntry;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Companion conversation data ({@code assets/kotobacraft/data/companion_dialogues.json}). Pure Java (no Minecraft
 * classes): shared by the server (which picks lines) and the client (speech bubble, reactions).
 * <p>
 * Each dialogue becomes one lexicon entry {@code kotoba:companion/<id>} whose target is the first reply and whose
 * aliases are every reply, so the normal voice challenge accepts any listed reply.
 */
public final class CompanionDialogues {
    public static final String PATH = "/assets/kotobacraft/data/companion_dialogues.json";
    public static final String ID_PREFIX = "kotoba:companion/";
    public static final String CATEGORY = "companion";
    public static final Set<String> TRIGGERS = Set.of("talk", "night", "morning", "diamond", "hurt", "place_block",
            "build_tall", "nether", "end", "idle");

    private static final String PUNCT = "、。！？!?…〜 　「」";

    /** One spoken line; {@code gloss} concatenated equals {@code kanji} ignoring punctuation (may be null). */
    public static final class Line {
        public String kanji;
        public String kana;
        public String ko;
        public List<LexiconEntry.Gloss> gloss;

        public Line() {}

        public Line(String kanji, String kana, String ko) {
            this.kanji = kanji;
            this.kana = kana;
            this.ko = ko;
        }
    }

    public static final class Dialogue {
        public String id;
        public String trigger;
        public String icon;
        public Line npc;
        public List<Line> replies = new ArrayList<>();
        public Line reactOk;

        public String lexiconId() {
            return ID_PREFIX + id;
        }

        /** The model reply (first one). */
        public Line target() {
            return replies.getFirst();
        }

        boolean valid() {
            return id != null && !id.isBlank() && TRIGGERS.contains(trigger) && npc != null && npc.kanji != null
                    && replies != null && !replies.isEmpty() && replies.stream().allMatch(r -> r != null && r.kanji != null
                    && r.kana != null && !r.kana.isBlank());
        }
    }

    private static volatile List<Dialogue> all;

    private CompanionDialogues() {}

    public static List<Dialogue> parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        List<Dialogue> list = Json.SNAKE.fromJson(root.get("dialogues"), new TypeToken<List<Dialogue>>() {}.getType());
        List<Dialogue> out = new ArrayList<>();
        if (list != null) for (Dialogue d : list) if (d != null && d.valid()) out.add(d);
        return out;
    }

    /** Embedded dialogues (loaded once; empty list if the resource is missing or broken). */
    public static List<Dialogue> all() {
        List<Dialogue> a = all;
        if (a == null) {
            try (InputStream in = CompanionDialogues.class.getResourceAsStream(PATH)) {
                if (in == null) throw new IllegalStateException("missing " + PATH);
                try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    StringBuilder sb = new StringBuilder();
                    char[] buf = new char[8192];
                    int n;
                    while ((n = r.read(buf)) >= 0) sb.append(buf, 0, n);
                    a = List.copyOf(parse(sb.toString()));
                }
            } catch (Exception e) {
                System.err.println("[KotobaCraft] companion dialogues: " + e);
                a = List.of();
            }
            all = a;
        }
        return a;
    }

    public static List<Dialogue> byTrigger(String trigger) {
        List<Dialogue> out = new ArrayList<>();
        for (Dialogue d : all()) if (d.trigger.equals(trigger)) out.add(d);
        return out;
    }

    /** Dialogue for a lexicon id {@code kotoba:companion/<id>}, or null. */
    public static Dialogue byLexiconId(String lexiconId) {
        if (lexiconId == null || !lexiconId.startsWith(ID_PREFIX)) return null;
        String id = lexiconId.substring(ID_PREFIX.length());
        for (Dialogue d : all()) if (d.id.equals(id)) return d;
        return null;
    }

    /** Challenge-card meaning line: {@code 말해 보기: 「A」 또는 「B」}. */
    public static String promptLine(Dialogue d) {
        StringBuilder sb = new StringBuilder("말해 보기: ");
        for (int i = 0; i < d.replies.size(); i++) {
            if (i > 0) sb.append(" 또는 ");
            sb.append('「').append(d.replies.get(i).kanji).append('」');
        }
        return sb.toString();
    }

    /** The companion's gentle model answer after a miss: 「家を作ってる」って言えばいいよ. */
    public static Line hint(Dialogue d) {
        Line t = d.target();
        Line h = new Line("「" + t.kanji + "」って言えばいいよ", t.kana + "っていえばいいよ",
                "「" + t.kanji + "」(" + t.ko + ")라고 말하면 돼");
        if (t.gloss != null && !t.gloss.isEmpty()) {
            h.gloss = new ArrayList<>(t.gloss);
            h.gloss.add(new LexiconEntry.Gloss("って", "って", "~라고", "particle"));
            LexiconEntry.Gloss ieba = new LexiconEntry.Gloss("言えば", "いえば", "말하면", "verb");
            ieba.base = "言う";
            ieba.baseR = "いう";
            ieba.baseKo = "말하다";
            ieba.note = "~ば = ~하면";
            h.gloss.add(ieba);
            h.gloss.add(new LexiconEntry.Gloss("いい", "いい", "좋다", "adj"));
            h.gloss.add(new LexiconEntry.Gloss("よ", "よ", "~야", "particle"));
        }
        return h;
    }

    static String stripPunct(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().filter(c -> PUNCT.indexOf(c) < 0).forEach(sb::appendCodePoint);
        return sb.toString();
    }

    /** Lexicon entry for a dialogue: target = first reply, aliases = every reply (kana + written form). */
    public static LexiconEntry toEntry(Dialogue d) {
        Line t = d.target();
        LexiconEntry e = new LexiconEntry();
        e.id = d.lexiconId();
        e.category = CATEGORY;
        e.icon = d.icon;
        e.ko = promptLine(d);
        LexiconEntry.Ja ja = new LexiconEntry.Ja();
        ja.kanji = t.kanji;
        ja.display = t.kana;
        ja.kana = t.kana;
        Set<String> aliases = new LinkedHashSet<>();
        for (Line r : d.replies) {
            aliases.add(r.kana);
            aliases.add(stripPunct(r.kanji));
        }
        aliases.removeIf(String::isBlank);
        ja.aliases = new ArrayList<>(aliases);
        ja.gloss = t.gloss == null || t.gloss.isEmpty() ? null : new ArrayList<>(t.gloss);
        e.ja = ja;
        return e;
    }

    public static Map<String, LexiconEntry> lexiconEntries() {
        Map<String, LexiconEntry> out = new LinkedHashMap<>();
        for (Dialogue d : all()) out.put(d.lexiconId(), toEntry(d));
        return out;
    }

    /** Gloss as a compact snake_case JSON array ("" when none), for the CompanionSay payload. */
    public static String glossJson(Line l) {
        return l == null || l.gloss == null || l.gloss.isEmpty() ? "" : Json.SNAKE.toJson(l.gloss);
    }

    public static List<LexiconEntry.Gloss> parseGloss(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<LexiconEntry.Gloss> g = Json.SNAKE.fromJson(json, new TypeToken<List<LexiconEntry.Gloss>>() {}.getType());
            return g == null ? List.of() : g;
        } catch (Exception e) {
            return List.of();
        }
    }
}
