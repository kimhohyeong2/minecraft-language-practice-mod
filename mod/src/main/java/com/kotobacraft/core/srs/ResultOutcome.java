package com.kotobacraft.core.srs;

/** What the state machine decided for one resolved challenge; the server turns it into game effects. */
public record ResultOutcome(
        Tier tier,
        int oldLevel,
        int newLevel,
        int combo,
        int kotobaXpGained,
        /** Fail absorbed by the 言葉の盾 shield: item and combo are kept. */
        boolean shieldUsed,
        /** Fever level newly reached by this pass (0 = none, 1..3 for combo 3/5/10). */
        int feverTriggered,
        /** Active fever level after this result. */
        int feverLevel,
        /** Fails in a row reached the debuff threshold. */
        boolean applyDebuff,
        /** The item should be removed / sealed. */
        boolean loseItem) {
}
