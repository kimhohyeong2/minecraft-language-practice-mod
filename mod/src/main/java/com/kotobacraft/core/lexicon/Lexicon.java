package com.kotobacraft.core.lexicon;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Immutable id -> entry map with simple search. */
public final class Lexicon {
    public static final Lexicon EMPTY = new Lexicon(Map.of(), "empty");

    private final Map<String, LexiconEntry> entries;
    private final String source;

    public Lexicon(Map<String, LexiconEntry> entries, String source) {
        this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        this.source = source;
    }

    /** This lexicon plus {@code extra} entries for ids it doesn't cover (hand-made entries always win). */
    public Lexicon withFallback(Map<String, LexiconEntry> extra) {
        Map<String, LexiconEntry> merged = new LinkedHashMap<>(entries);
        extra.forEach(merged::putIfAbsent);
        return new Lexicon(merged, source + " + auto(" + extra.size() + ")");
    }

    public LexiconEntry get(String id) {
        return id == null ? null : entries.get(id);
    }

    public boolean contains(String id) {
        return id != null && entries.containsKey(id);
    }

    public Collection<LexiconEntry> all() {
        return entries.values();
    }

    public int size() {
        return entries.size();
    }

    public String source() {
        return source;
    }

    /** Case-insensitive search over id, kana, kanji, Korean and English. Empty query returns everything. */
    public List<LexiconEntry> search(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<LexiconEntry> out = new ArrayList<>();
        for (LexiconEntry e : entries.values()) {
            if (q.isEmpty() || matches(e, q)) out.add(e);
        }
        return out;
    }

    private static boolean matches(LexiconEntry e, String q) {
        if (contains(e.id, q) || contains(e.ko, q) || contains(e.category, q)) return true;
        if (e.ja != null && (contains(e.ja.kana, q) || contains(e.ja.kanji, q) || contains(e.ja.display, q))) return true;
        if (e.ja != null) for (String a : e.ja.aliases) if (contains(a, q)) return true;
        return e.en != null && contains(e.en.word, q);
    }

    private static boolean contains(String s, String q) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(q);
    }
}
