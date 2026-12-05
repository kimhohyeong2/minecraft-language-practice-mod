package com.kotobacraft.server;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.core.lexicon.LexiconEntry;
import com.kotobacraft.core.srs.MasteryRecord;
import com.kotobacraft.core.srs.PlayerKotobaState;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** {@code /kotoba stats}: prints the caller's study progress in chat. No permission required. */
final class StatsCommand {
    private static final int WEAK_LIMIT = 5;

    private StatsCommand() {}

    static LiteralArgumentBuilder<CommandSourceStack> node(Function<UUID, PlayerKotobaState> stateLookup) {
        return Commands.literal("stats").executes(c -> run(c.getSource(), stateLookup));
    }

    private static int run(CommandSourceStack src, Function<UUID, PlayerKotobaState> stateLookup) {
        ServerPlayer p = src.getPlayer();
        if (p == null) {
            src.sendFailure(Component.literal("[言霊] 플레이어만 사용할 수 있어요."));
            return 0;
        }
        PlayerKotobaState st = stateLookup.apply(p.getUUID());
        if (st == null) {
            src.sendFailure(Component.literal("[言霊] 아직 학습 기록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요."));
            return 0;
        }
        long now = System.currentTimeMillis();
        int learned = 0, mastered = 0, due = 0;
        List<Map.Entry<String, MasteryRecord>> weak = new ArrayList<>();
        for (Map.Entry<String, MasteryRecord> e : st.mastery.entrySet()) {
            MasteryRecord r = e.getValue();
            if (r == null) continue;
            if (r.level >= 1) learned++;
            if (r.level >= 5) mastered++;
            if (r.level >= 1 && r.isDue(now)) due++;
            if (r.level < 5 && (r.level >= 1 || r.fails > 0)) weak.add(e);
        }
        final String summary = "[言霊] 배운 단어 " + learned + " · 마스터(Lv5) " + mastered
                + " · 복습 대기 " + due + " · 현재 콤보 " + st.combo;
        src.sendSuccess(() -> Component.literal(summary), false);

        weak.sort(Comparator.<Map.Entry<String, MasteryRecord>>comparingInt(e -> e.getValue().level)
                .thenComparing(e -> -e.getValue().fails)
                .thenComparing(e -> -e.getValue().lastSeenMs));
        if (weak.isEmpty()) return 1;
        src.sendSuccess(() -> Component.literal("[言霊] 약한 단어:"), false);
        for (int i = 0; i < Math.min(WEAK_LIMIT, weak.size()); i++) {
            Map.Entry<String, MasteryRecord> e = weak.get(i);
            final String line = "  " + describe(e.getKey()) + "  Lv" + e.getValue().level + " · 실패 " + e.getValue().fails;
            src.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    private static String describe(String id) {
        LexiconEntry le = KotobaCraft.lexicon().get(id);
        if (le == null) return id;
        String word = null, kana = null;
        if (le.ja != null) {
            word = firstNonBlank(le.ja.display, le.ja.kanji, le.ja.kana);
            kana = le.ja.kana;
        }
        StringBuilder sb = new StringBuilder(word != null ? word : id);
        if (kana != null && !kana.isBlank() && !kana.equals(word)) sb.append(" (").append(kana).append(")");
        if (le.ko != null && !le.ko.isBlank()) sb.append(" — ").append(le.ko);
        return sb.toString();
    }

    private static String firstNonBlank(String... xs) {
        for (String x : xs) if (x != null && !x.isBlank()) return x;
        return null;
    }
}
