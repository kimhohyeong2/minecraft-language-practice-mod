package com.kotobacraft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.kotobacraft.KotobaCraft;
import com.kotobacraft.client.voice.SpeechService;
import com.kotobacraft.core.Json;
import com.kotobacraft.core.lexicon.LexiconEntry;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalItemTags;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gives every item a lesson: names come from the game's own ja_jp / ko_kr / en_us language files (read from the
 * player's game, never shipped with the mod), readings and accents from the speech engine's dictionary
 * ({@code POST /readings}). Readings are cached in {@code config/kotobacraft/auto_readings.json}.
 */
public final class AutoLexicon {
    private static final AtomicBoolean RUNNING = new AtomicBoolean();
    private static volatile boolean done;

    private AutoLexicon() {}

    public static boolean done() {
        return done;
    }

    /** Builds the missing lessons once per game session, as soon as the speech engine answers. */
    public static void ensure() {
        if (done || !RUNNING.compareAndSet(false, true)) return;
        Minecraft mc = Minecraft.getInstance();
        Map<String, String> ja, ko, en;
        try {
            ja = lang(mc, "ja_jp");
            ko = lang(mc, "ko_kr");
            en = lang(mc, "en_us");
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("[KotobaCraft] could not read language files: {}", e.toString());
            RUNNING.set(false);
            return;
        }
        Map<String, Item> missing = new LinkedHashMap<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) continue;
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            if (KotobaCraft.lexicon().contains(id)) continue;
            String name = ja.get(item.getDescriptionId());
            if (name != null && !name.isBlank() && !name.contains("%")) missing.put(id, item);
        }
        Path cacheFile = FabricLoader.getInstance().getConfigDir().resolve("kotobacraft").resolve("auto_readings.json");
        Map<String, JsonObject> cache = readCache(cacheFile);
        if (applyOverrides(cache, missing, ja)) writeCache(cacheFile, cache);
        List<String> need = new ArrayList<>();
        for (Item item : missing.values()) {
            String name = ja.get(item.getDescriptionId());
            if (!cache.containsKey(name) && !need.contains(name)) need.add(name);
        }
        CompletableFuture<Void> fetch = need.isEmpty() ? CompletableFuture.completedFuture(null)
                : SpeechService.get().client().readings(need).thenAccept(arr -> {
                    for (JsonElement el : arr) {
                        JsonObject o = el.getAsJsonObject();
                        cache.put(o.get("text").getAsString(), o);
                    }
                    writeCache(cacheFile, cache);
                });
        fetch.whenComplete((v, err) -> {
            if (err != null) {
                KotobaCraft.LOGGER.warn("[KotobaCraft] auto lessons postponed (speech engine): {}", err.toString());
                RUNNING.set(false);
                return;
            }
            Map<String, LexiconEntry> generated = new LinkedHashMap<>();
            missing.forEach((id, item) -> {
                String key = item.getDescriptionId();
                JsonObject r = cache.get(ja.get(key));
                LexiconEntry e = r == null ? null : build(id, item, ja.get(key), ko.get(key), en.get(key), r);
                if (e != null) generated.put(id, e);
            });
            mc.execute(() -> KotobaCraft.addGenerated(generated));
            done = true;
        });
    }

    /**
     * Bundled hand-checked readings ({@code reading_overrides.json}: Japanese name -> hiragana) for names the
     * dictionary misreads. Replaces cached entries whose kana differs; returns true if the cache changed.
     */
    private static boolean applyOverrides(Map<String, JsonObject> cache, Map<String, Item> missing, Map<String, String> ja) {
        Map<String, String> ov = new LinkedHashMap<>();
        try (var in = AutoLexicon.class.getResourceAsStream("/assets/kotobacraft/reading_overrides.json")) {
            if (in == null) return false;
            JsonObject o = JsonParser.parseReader(new java.io.InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            o.entrySet().forEach(en -> ov.put(en.getKey(), en.getValue().getAsString()));
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("[KotobaCraft] could not read reading overrides: {}", e.toString());
            return false;
        }
        boolean changed = false;
        for (Item item : missing.values()) {
            String name = ja.get(item.getDescriptionId());
            String kana = name == null ? null : ov.get(name);
            if (kana == null || kana.isBlank()) continue;
            JsonObject old = cache.get(name);
            if (old != null && old.has("kana") && kana.equals(old.get("kana").getAsString())) continue;
            JsonObject r = new JsonObject();
            r.addProperty("text", name);
            r.addProperty("kana", kana);
            JsonArray morae = new JsonArray();
            morae(kana).forEach(morae::add);
            r.add("morae", morae);
            r.addProperty("accent_nucleus", -1);
            r.add("contour", new JsonArray());
            cache.put(name, r);
            changed = true;
        }
        return changed;
    }

    /** Splits kana into morae; small ゃゅょぁぃぅぇぉゎ attach to the previous character. */
    static List<String> morae(String kana) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < kana.length(); i++) {
            char c = kana.charAt(i);
            if ("ゃゅょぁぃぅぇぉゎャュョァィゥェォヮ".indexOf(c) >= 0 && !out.isEmpty()) {
                out.set(out.size() - 1, out.get(out.size() - 1) + c);
            } else {
                out.add(String.valueOf(c));
            }
        }
        return out;
    }

    static LexiconEntry build(String id, Item item, String jaName, String koName, String enName, JsonObject r) {
        String kana = r.has("kana") ? r.get("kana").getAsString() : "";
        if (kana.isBlank()) return null;
        LexiconEntry e = new LexiconEntry();
        e.id = id;
        e.category = item instanceof BlockItem ? "block" : "item";
        e.ko = koName != null ? koName : "";
        LexiconEntry.Ja j = new LexiconEntry.Ja();
        j.kanji = jaName;
        j.display = jaName;
        j.kana = kana;
        j.morae = strings(r.getAsJsonArray("morae"));
        j.accentNucleus = r.has("accent_nucleus") ? r.get("accent_nucleus").getAsInt() : -1;
        j.contour = r.has("contour") ? strings(r.getAsJsonArray("contour")) : new ArrayList<>();
        j.aliases = new ArrayList<>(List.of(jaName, kana));
        j.carrierPhrases = new ArrayList<>(List.of(kana + "です"));
        String obj = particle(e.ko, "을", "를");
        String subj = particle(e.ko, "이", "가");
        String topic = particle(e.ko, "은", "는");
        var holder = item.builtInRegistryHolder();
        if (item.components().has(DataComponents.FOOD)) {
            addSentence(j, "を食べる", "をたべる", obj, "먹는다");
            addSentence(j, "が食べたい", "がたべたい", obj, "먹고 싶다");
            addSentence(j, "をください", "をください", obj, "주세요");
            addSentence(j, "はおいしい", "はおいしい", topic, "맛있다");
        } else if (holder.is(ConventionalItemTags.TOOLS) || holder.is(ConventionalItemTags.ARMORS)) {
            addSentence(j, "を使う", "をつかう", obj, "쓴다");
            addSentence(j, "を作ろう", "をつくろう", obj, "만들자");
            addSentence(j, "が壊れた", "がこわれた", subj, "망가졌다");
            addSentence(j, "を貸して", "をかして", obj, "빌려줘");
        } else if (item instanceof BlockItem || holder.is(ConventionalItemTags.INGOTS)
                || holder.is(ConventionalItemTags.GEMS) || holder.is(ConventionalItemTags.NUGGETS)
                || holder.is(ConventionalItemTags.RAW_MATERIALS) || holder.is(ConventionalItemTags.DUSTS)
                || holder.is(ConventionalItemTags.RODS)) {
            addSentence(j, "を置く", "をおく", obj, "놓는다");
            addSentence(j, "を集める", "をあつめる", obj, "모은다");
            addSentence(j, "が足りない", "がたりない", subj, "부족하다");
            addSentence(j, "はどこ？", "はどこ", topic, "어디 있어?");
        } else {
            addSentence(j, "を手に入れた", "をてにいれた", obj, "손에 넣었다");
            addSentence(j, "がほしい", "がほしい", obj, "갖고 싶다");
            addSentence(j, "を見せて", "をみせて", obj, "보여줘");
            addSentence(j, "はどこにある？", "はどこにある", topic, "어디에 있어?");
        }
        j.sentence = j.sentences.removeFirst(); // Also expose a phrase to legacy consumers.
        e.ja = j;
        if (enName != null && !enName.isBlank()) {
            LexiconEntry.En en = new LexiconEntry.En();
            en.word = enName.toLowerCase(java.util.Locale.ROOT);
            en.stressSyllables = new ArrayList<>();
            LexiconEntry.EnSentence es = new LexiconEntry.EnSentence();
            es.text = "I got " + en.word;
            es.ko = obj.isEmpty() ? "" : obj + " 손에 넣었다";
            en.sentence = es;
            e.en = en;
        }
        return e;
    }

    private static void addSentence(LexiconEntry.Ja j, String kanji, String kana, String koNoun, String koEnding) {
        var s = new LexiconEntry.JaSentence();
        s.kanji = j.kanji + kanji;
        s.kana = j.kana + kana;
        s.ko = koNoun.isEmpty() ? "" : koNoun + " " + koEnding;
        s.morae.addAll(j.morae);
        s.morae.addAll(morae(kana));
        j.sentences.add(s);
    }

    private static String particle(String word, String consonant, String vowel) {
        if (word.isBlank()) return "";
        char last = word.charAt(word.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) return word + consonant + "(" + vowel + ")";
        return word + ((last - 0xAC00) % 28 == 0 ? vowel : consonant);
    }

    private static List<String> strings(JsonArray a) {
        List<String> out = new ArrayList<>();
        if (a != null) a.forEach(x -> out.add(x.getAsString()));
        return out;
    }

    /** The vanilla file (first in the stack), so resource packs that decorate names don't leak in. */
    private static Map<String, String> lang(Minecraft mc, String code) throws Exception {
        List<Resource> stack = mc.getResourceManager().getResourceStack(Identifier.withDefaultNamespace("lang/" + code + ".json"));
        Map<String, String> out = new LinkedHashMap<>();
        if (stack.isEmpty()) return out;
        try (Reader in = stack.get(0).openAsReader()) {
            JsonObject o = JsonParser.parseReader(in).getAsJsonObject();
            o.entrySet().forEach(en -> { if (en.getValue().isJsonPrimitive()) out.put(en.getKey(), en.getValue().getAsString()); });
        }
        return out;
    }

    private static Map<String, JsonObject> readCache(Path f) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        try {
            if (Files.isRegularFile(f)) {
                JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
                o.entrySet().forEach(en -> out.put(en.getKey(), en.getValue().getAsJsonObject()));
            }
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("[KotobaCraft] ignoring bad {}: {}", f, e.toString());
        }
        return out;
    }

    private static void writeCache(Path f, Map<String, JsonObject> cache) {
        try {
            Files.createDirectories(f.getParent());
            JsonObject o = new JsonObject();
            cache.forEach(o::add);
            Files.writeString(f, Json.PRETTY.toJson(o), StandardCharsets.UTF_8);
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("[KotobaCraft] could not save {}: {}", f, e.toString());
        }
    }
}
