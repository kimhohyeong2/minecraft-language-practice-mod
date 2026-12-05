package com.kotobacraft.core.reward;

/**
 * A reward/penalty effect described without Minecraft types.
 *
 * @param effect lowercase vanilla mob-effect path (e.g. "haste") or a pseudo effect: "xp" (amplifier = points)
 */
public record BuffSpec(String effect, int durationTicks, int amplifier) {
}
