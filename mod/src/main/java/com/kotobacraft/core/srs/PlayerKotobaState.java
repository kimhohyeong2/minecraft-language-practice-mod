package com.kotobacraft.core.srs;

import com.kotobacraft.core.Json;
import com.kotobacraft.core.reward.Fever;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Persistent per-player learning state: SRS mastery per lexicon id, combo, Kotoba XP, fever and shield.
 * Serialized to JSON ({@code <world>/kotobacraft/players/<uuid>.json}) and synced to the client.
 */
public final class PlayerKotobaState {
    public int version = 1;
    public Map<String, MasteryRecord> mastery = new LinkedHashMap<>();
    public int combo;
    public int bestCombo;
    public long kotobaXp;
    /** Old saves have spent zero points, so their earned XP is immediately available. */
    private long spentPoints;
    public int consecutiveFails;
    /** 言葉の盾 charges (absorb one failure each). */
    public int shieldCharges;
    public int feverLevel;
    public long feverUntilMs;
    public long totalPasses;
    public long totalPerfects;
    public long totalFails;

    public long points() {
        return kotobaXp - spentPoints;
    }

    public boolean spendPoints(int price) {
        if (price <= 0 || price > points()) return false;
        spentPoints += price;
        return true;
    }

    public MasteryRecord record(String id) {
        return mastery.computeIfAbsent(id, k -> new MasteryRecord());
    }

    public MasteryRecord peek(String id) {
        return mastery.get(id);
    }

    public int level(String id) {
        MasteryRecord r = mastery.get(id);
        return r == null ? 0 : r.level;
    }

    /** True when a challenge should fire for this word: never seen, Lv.0, or protection cooldown expired. */
    public boolean shouldTrigger(String id, long nowMs) {
        MasteryRecord r = mastery.get(id);
        return r == null || r.isDue(nowMs);
    }

    /** Due for a hold/use refresher: already learned at least once and the cooldown expired. */
    public boolean isDueRefresher(String id, long nowMs) {
        MasteryRecord r = mastery.get(id);
        return r != null && r.level >= 1 && r.isDue(nowMs);
    }

    public int activeFeverLevel(long nowMs) {
        if (feverLevel > 0 && nowMs >= feverUntilMs) feverLevel = 0;
        return feverLevel;
    }

    /**
     * Applies a graded result.
     *
     * @param updateMastery false for event challenges that don't belong to an item (still affects combo/XP)
     */
    public ResultOutcome apply(String id, Tier tier, long nowMs, double cooldownScale, int failsForDebuff, boolean updateMastery) {
        return apply(id, tier, nowMs, cooldownScale, failsForDebuff, updateMastery, false);
    }

    /**
     * @param phrase the player answered with the short sentence instead of the bare word: a pass is worth double
     *               言霊XP and two mastery levels (longer protection), and a fail never costs the item.
     */
    public ResultOutcome apply(String id, Tier tier, long nowMs, double cooldownScale, int failsForDebuff, boolean updateMastery,
                               boolean phrase) {
        MasteryRecord r = record(id);
        int oldLevel = r.level;
        r.lastSeenMs = nowMs;
        int fever = activeFeverLevel(nowMs);

        if (tier == Tier.SKIPPED) {
            if (updateMastery) r.dueAtMs = SrsMath.nextDueAt(r.level, tier, nowMs, cooldownScale);
            return new ResultOutcome(tier, oldLevel, r.level, combo, 0, false, 0, fever, false, false);
        }

        if (tier.passed()) {
            consecutiveFails = 0;
            totalPasses++;
            r.passes++;
            if (updateMastery) {
                r.level = SrsMath.nextLevel(r.level, tier);
                if (phrase) r.level = SrsMath.nextLevel(r.level, tier);
                r.dueAtMs = SrsMath.nextDueAt(r.level, tier, nowMs, cooldownScale);
            }
            int triggered = 0;
            if (tier == Tier.PERFECT) {
                r.perfects++;
                totalPerfects++;
                combo++;
                bestCombo = Math.max(bestCombo, combo);
                triggered = Fever.levelForCombo(combo);
                if (triggered > 0) {
                    feverLevel = Math.max(feverLevel, triggered);
                    feverUntilMs = Math.max(feverUntilMs, nowMs + Fever.durationMs(triggered));
                    shieldCharges = Math.min(Fever.MAX_SHIELDS, shieldCharges + 1);
                    fever = feverLevel;
                }
            }
            int base = (tier == Tier.PERFECT ? 10 : 5) * (phrase ? 2 : 1);
            int xp = (int) Math.round(base * Fever.xpMultiplier(fever));
            kotobaXp += xp;
            return new ResultOutcome(tier, oldLevel, r.level, combo, xp, false, triggered, fever, false, false);
        }

        // FAIL / TIMEOUT
        if (shieldCharges > 0) {
            shieldCharges--;
            if (updateMastery) r.dueAtMs = SrsMath.nextDueAt(r.level, tier, nowMs, cooldownScale);
            return new ResultOutcome(tier, oldLevel, r.level, combo, 0, true, 0, fever, false, false);
        }
        r.fails++;
        totalFails++;
        combo = 0;
        consecutiveFails++;
        feverLevel = 0;
        feverUntilMs = 0;
        if (updateMastery) {
            r.level = SrsMath.nextLevel(r.level, tier);
            r.dueAtMs = SrsMath.nextDueAt(r.level, tier, nowMs, cooldownScale);
        }
        boolean debuff = consecutiveFails >= Math.max(1, failsForDebuff);
        return new ResultOutcome(tier, oldLevel, r.level, 0, 0, false, 0, 0, debuff, !phrase);
    }

    public String toJson() {
        return Json.PRETTY.toJson(this);
    }

    public String toCompactJson() {
        return Json.COMPACT.toJson(this);
    }

    public static PlayerKotobaState fromJson(String json) {
        PlayerKotobaState s = Json.PRETTY.fromJson(json, PlayerKotobaState.class);
        if (s == null) s = new PlayerKotobaState();
        if (s.mastery == null) s.mastery = new LinkedHashMap<>();
        s.mastery.values().removeIf(java.util.Objects::isNull);
        s.mastery.values().forEach(r -> r.level = SrsMath.clampLevel(r.level));
        return s;
    }
}
