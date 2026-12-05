package com.kotobacraft.core;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** Shared Gson instances. Pure Java (no Minecraft classes) so it is unit-testable. */
public final class Json {
    /** camelCase fields (config / player state files). */
    public static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create();
    public static final Gson COMPACT = new GsonBuilder().disableHtmlEscaping().create();
    /** snake_case wire format used by the speech-engine HTTP API and lexicon (CONTRACTS.md). */
    public static final Gson SNAKE = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .disableHtmlEscaping()
            .create();

    private Json() {}
}
