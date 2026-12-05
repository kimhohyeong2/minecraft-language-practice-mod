package com.kotobacraft.core.reward;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Contextual survival buffs for a Perfect pass, by lexicon category, plus fever extras and fail debuffs. */
public final class RewardPlanner {
    private RewardPlanner() {}

    public static List<BuffSpec> perfectBuffs(String category, int feverLevel) {
        List<BuffSpec> out = new ArrayList<>();
        int amp = feverLevel >= 2 ? 1 : 0;
        String cat = category == null ? "" : category.toLowerCase(Locale.ROOT);
        switch (cat) {
            case "food" -> {
                out.add(new BuffSpec("absorption", 20 * 30, amp));
                out.add(new BuffSpec("saturation", 2, 0));
            }
            case "tool" -> out.add(new BuffSpec("haste", 20 * 30, amp));
            case "weapon" -> out.add(new BuffSpec("strength", 20 * 20, amp));
            case "armor" -> out.add(new BuffSpec("resistance", 20 * 20, amp));
            case "ore", "gem", "mineral" -> {
                out.add(new BuffSpec("xp", 0, 5 + 3 * feverLevel));
                out.add(new BuffSpec("luck", 20 * 60, amp));
            }
            case "block", "item", "material" -> out.add(new BuffSpec("speed", 20 * 15, 0));
            default -> { }
        }
        if (feverLevel >= 1) out.add(new BuffSpec("xp", 0, 2 * feverLevel));
        if (feverLevel >= 3) out.add(new BuffSpec("regeneration", 20 * 5, 0));
        return out;
    }

    /** Light 2–3 s debuff after consecutive fails; rotates by fail count so it varies. */
    public static BuffSpec failDebuff(int consecutiveFails) {
        return switch (Math.floorMod(consecutiveFails, 3)) {
            case 0 -> new BuffSpec("nausea", 60, 0);
            case 1 -> new BuffSpec("weakness", 50, 0);
            default -> new BuffSpec("mining_fatigue", 50, 0);
        };
    }
}
