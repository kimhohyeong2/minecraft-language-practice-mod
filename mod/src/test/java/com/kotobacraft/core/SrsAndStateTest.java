package com.kotobacraft.core;

import com.kotobacraft.core.reward.BuffSpec;
import com.kotobacraft.core.reward.Fever;
import com.kotobacraft.core.reward.RewardPlanner;
import com.kotobacraft.core.srs.MasteryRecord;
import com.kotobacraft.core.srs.PlayerKotobaState;
import com.kotobacraft.core.srs.ResultOutcome;
import com.kotobacraft.core.srs.SrsMath;
import com.kotobacraft.core.srs.Tier;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SrsAndStateTest {
    private static final long MIN = 60_000L;
    private static final long T0 = 1_700_000_000_000L;

    @Test
    void cooldownIntervalsMatchDesign() {
        assertEquals(0, SrsMath.cooldownMs(0, 1.0));
        assertEquals(3 * MIN, SrsMath.cooldownMs(1, 1.0));
        assertEquals(7 * MIN, SrsMath.cooldownMs(2, 1.0));
        assertEquals(15 * MIN, SrsMath.cooldownMs(3, 1.0));
        assertEquals(30 * MIN, SrsMath.cooldownMs(4, 1.0));
        assertEquals(60 * MIN, SrsMath.cooldownMs(5, 1.0));
        assertEquals(60 * MIN, SrsMath.cooldownMs(9, 1.0), "levels clamp to 5");
    }

    @Test
    void cooldownScaleMultiplies() {
        assertEquals(6 * MIN, SrsMath.cooldownMs(1, 2.0));
        assertEquals(30 * MIN, SrsMath.cooldownMs(5, 0.5));
        assertEquals(3 * MIN, SrsMath.cooldownMs(1, 0), "invalid scale falls back to 1.0");
        assertEquals(3 * MIN, SrsMath.cooldownMs(1, Double.NaN));
    }

    @Test
    void levelTransitions() {
        assertEquals(1, SrsMath.nextLevel(0, Tier.GOOD));
        assertEquals(5, SrsMath.nextLevel(5, Tier.PERFECT));
        assertEquals(2, SrsMath.nextLevel(3, Tier.FAIL));
        assertEquals(0, SrsMath.nextLevel(0, Tier.TIMEOUT));
        assertEquals(3, SrsMath.nextLevel(3, Tier.SKIPPED));
        assertEquals(T0 + 15 * MIN, SrsMath.nextDueAt(3, Tier.GOOD, T0, 1.0));
        assertEquals(T0, SrsMath.nextDueAt(2, Tier.FAIL, T0, 1.0), "a failed word is asked again as soon as you get it back");
        assertEquals(T0 + SrsMath.SKIP_RETRY_DELAY_MS, SrsMath.nextDueAt(2, Tier.SKIPPED, T0, 1.0));
    }

    @Test
    void pickupTriggersUntilPassedThenProtectedThenDue() {
        PlayerKotobaState s = new PlayerKotobaState();
        String apple = "minecraft:apple";
        assertTrue(s.shouldTrigger(apple, T0), "never-seen word triggers on pickup");
        assertFalse(s.isDueRefresher(apple, T0), "unlearned word is not a refresher");

        ResultOutcome o = s.apply(apple, Tier.GOOD, T0, 1.0, 2, true);
        assertEquals(0, o.oldLevel());
        assertEquals(1, o.newLevel());
        assertFalse(o.loseItem());
        assertFalse(s.shouldTrigger(apple, T0 + 2 * MIN), "Lv.1 protected for 3 minutes");
        assertTrue(s.shouldTrigger(apple, T0 + 3 * MIN));
        assertTrue(s.isDueRefresher(apple, T0 + 3 * MIN), "due -> hold/use refresher");

        s.apply(apple, Tier.PERFECT, T0 + 3 * MIN, 1.0, 2, true);
        assertEquals(2, s.level(apple));
        assertEquals(T0 + 3 * MIN + 7 * MIN, s.peek(apple).dueAtMs);
    }

    @Test
    void failLosesItemResetsComboAndDebuffsOnSecondFail() {
        PlayerKotobaState s = new PlayerKotobaState();
        s.apply("a", Tier.PERFECT, T0, 1.0, 2, true);
        s.apply("b", Tier.PERFECT, T0, 1.0, 2, true);
        assertEquals(2, s.combo);
        ResultOutcome f1 = s.apply("a", Tier.FAIL, T0, 1.0, 2, true);
        assertTrue(f1.loseItem());
        assertFalse(f1.applyDebuff());
        assertEquals(0, s.combo);
        assertEquals(0, s.level("a"), "Lv.1 -> Lv.0 on fail");
        ResultOutcome f2 = s.apply("b", Tier.TIMEOUT, T0, 1.0, 2, true);
        assertTrue(f2.applyDebuff(), "2 consecutive fails -> light debuff");
        s.apply("c", Tier.GOOD, T0, 1.0, 2, true);
        assertEquals(0, s.consecutiveFails);
    }

    @Test
    void perfectComboTriggersFeverAndShieldAbsorbsOneMistake() {
        PlayerKotobaState s = new PlayerKotobaState();
        ResultOutcome last = null;
        for (int i = 0; i < 3; i++) last = s.apply("w" + i, Tier.PERFECT, T0, 1.0, 2, true);
        assertEquals(1, last.feverTriggered());
        assertEquals(1, s.activeFeverLevel(T0 + 1000));
        assertEquals(0, s.activeFeverLevel(T0 + Fever.durationMs(1) + 1), "fever expires");
        assertEquals(1, s.shieldCharges);
        assertEquals(15, last.kotobaXpGained(), "fever Lv.1 = 1.5x XP on the triggering perfect");

        ResultOutcome blocked = s.apply("w0", Tier.FAIL, T0, 1.0, 2, true);
        assertTrue(blocked.shieldUsed());
        assertFalse(blocked.loseItem(), "言葉の盾 keeps the item");
        assertEquals(3, s.combo, "and the combo");
        assertEquals(0, s.shieldCharges);
        assertTrue(s.apply("w0", Tier.FAIL, T0, 1.0, 2, true).loseItem());
    }

    @Test
    void feverThresholds() {
        assertEquals(0, Fever.levelForCombo(2));
        assertEquals(1, Fever.levelForCombo(3));
        assertEquals(2, Fever.levelForCombo(5));
        assertEquals(3, Fever.levelForCombo(10));
        assertEquals(3, Fever.levelForCombo(15));
        assertEquals(0, Fever.levelForCombo(11));
    }

    @Test
    void skippedChangesNothingButDelaysRetrigger() {
        PlayerKotobaState s = new PlayerKotobaState();
        ResultOutcome o = s.apply("x", Tier.SKIPPED, T0, 1.0, 2, true);
        assertFalse(o.loseItem());
        assertEquals(0, s.level("x"));
        assertFalse(s.shouldTrigger("x", T0 + 30_000));
        assertTrue(s.shouldTrigger("x", T0 + SrsMath.SKIP_RETRY_DELAY_MS));
    }

    @Test
    void stateJsonRoundTrip() {
        PlayerKotobaState s = new PlayerKotobaState();
        s.apply("minecraft:apple", Tier.PERFECT, T0, 1.0, 2, true);
        s.kotobaXp = 1234;
        PlayerKotobaState back = PlayerKotobaState.fromJson(s.toJson());
        MasteryRecord r = back.peek("minecraft:apple");
        assertNotNull(r);
        assertEquals(1, r.level);
        assertEquals(T0 + 3 * MIN, r.dueAtMs);
        assertEquals(1234, back.kotobaXp);
        assertEquals(1, back.combo);
        // tolerant of garbage levels / missing map
        PlayerKotobaState weird = PlayerKotobaState.fromJson("{\"mastery\":{\"a\":{\"level\":99}},\"combo\":2}");
        assertEquals(5, weird.level("a"));
        assertNotNull(PlayerKotobaState.fromJson("{}").mastery);
    }

    @Test
    void shopPointsTrackPassRewardsAndPersistSpending() {
        PlayerKotobaState s = PlayerKotobaState.fromJson("{\"kotobaXp\":15}");
        assertEquals(15, s.points());
        assertTrue(s.spendPoints(15));
        assertFalse(s.spendPoints(1));
        assertFalse(s.spendPoints(-1));
        assertEquals(0, s.points());
        assertEquals(15, s.kotobaXp);

        long earned = 0;
        for (Tier tier : List.of(Tier.GOOD, Tier.PERFECT, Tier.PERFECT, Tier.PERFECT, Tier.FAIL, Tier.TIMEOUT, Tier.SKIPPED)) {
            earned += s.apply("apple", tier, T0, 1.0, 2, true, true).kotobaXpGained();
            assertEquals(earned, s.points());
        }
        PlayerKotobaState loaded = PlayerKotobaState.fromJson(s.toJson());
        assertEquals(earned, loaded.points());
        assertEquals(15 + earned, loaded.kotobaXp);
    }

    @Test
    void contextualPerfectBuffs() {
        assertTrue(names(RewardPlanner.perfectBuffs("food", 0)).containsAll(List.of("absorption", "saturation")));
        assertEquals(List.of("haste"), names(RewardPlanner.perfectBuffs("tool", 0)));
        assertEquals(List.of("strength"), names(RewardPlanner.perfectBuffs("weapon", 0)));
        assertEquals(List.of("resistance"), names(RewardPlanner.perfectBuffs("armor", 0)));
        assertTrue(names(RewardPlanner.perfectBuffs("ore", 0)).containsAll(List.of("xp", "luck")));
        assertEquals(1, RewardPlanner.perfectBuffs("tool", 2).get(0).amplifier(), "fever Lv.2 -> Haste II");
        BuffSpec d = RewardPlanner.failDebuff(2);
        assertTrue(d.durationTicks() >= 40 && d.durationTicks() <= 60, "2-3 second debuff");
    }

    private static List<String> names(List<BuffSpec> l) {
        return l.stream().map(BuffSpec::effect).toList();
    }

    @Test
    void sentenceAnswersEarnMoreAndNeverCostTheItem() {
        PlayerKotobaState s = new PlayerKotobaState();
        s.apply("apple", Tier.GOOD, T0, 1.0, 2, true);          // Lv.1 (word)
        s.apply("apple", Tier.GOOD, T0 + 3 * MIN, 1.0, 2, true); // Lv.2 -> sentences from here
        ResultOutcome pass = s.apply("apple", Tier.GOOD, T0 + 10 * MIN, 1.0, 2, true, true);
        assertEquals(4, pass.newLevel(), "sentence pass = +2 levels");
        assertEquals(10, pass.kotobaXpGained(), "sentence pass = double XP");
        ResultOutcome miss = s.apply("apple", Tier.FAIL, T0 + 60 * MIN, 1.0, 2, true, true);
        assertFalse(miss.loseItem(), "a missed sentence keeps the item");
        assertEquals(3, miss.newLevel());
        assertTrue(s.apply("apple", Tier.FAIL, T0 + 61 * MIN, 1.0, 9, true, false).loseItem(), "word fails still cost the item");
    }
}
