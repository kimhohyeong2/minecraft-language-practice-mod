package com.kotobacraft.server;

import com.kotobacraft.core.reward.BuffSpec;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;

/** Particles, sounds, buffs and the 言霊 shockwave. */
public final class GameEffects {
    private static final Map<String, Holder<MobEffect>> EFFECTS = Map.ofEntries(
            Map.entry("absorption", MobEffects.ABSORPTION),
            Map.entry("saturation", MobEffects.SATURATION),
            Map.entry("haste", MobEffects.HASTE),
            Map.entry("strength", MobEffects.STRENGTH),
            Map.entry("resistance", MobEffects.RESISTANCE),
            Map.entry("luck", MobEffects.LUCK),
            Map.entry("speed", MobEffects.SPEED),
            Map.entry("regeneration", MobEffects.REGENERATION),
            Map.entry("nausea", MobEffects.NAUSEA),
            Map.entry("weakness", MobEffects.WEAKNESS),
            Map.entry("mining_fatigue", MobEffects.MINING_FATIGUE),
            Map.entry("slowness", MobEffects.SLOWNESS),
            Map.entry("hero_of_the_village", MobEffects.HERO_OF_THE_VILLAGE));

    private GameEffects() {}

    public static void apply(ServerPlayer p, List<BuffSpec> buffs) {
        for (BuffSpec b : buffs) apply(p, b);
    }

    public static void apply(ServerPlayer p, BuffSpec b) {
        if ("xp".equals(b.effect())) {
            ExperienceOrb.award(p.level(), p.position().add(0, 1, 0), Math.max(1, b.amplifier()));
            return;
        }
        Holder<MobEffect> eff = EFFECTS.get(b.effect());
        if (eff != null) p.addEffect(new MobEffectInstance(eff, b.durationTicks(), b.amplifier()));
    }

    public static void particles(ServerPlayer p, ParticleOptions type, int count, double spread, double speed) {
        ServerLevel level = p.level();
        level.sendParticles(type, p.getX(), p.getY() + 1.0, p.getZ(), count, spread, 0.6, spread, speed);
    }

    public static void sound(ServerPlayer p, SoundEvent sound, float volume, float pitch) {
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
    }

    /** 言葉の忘却! – the item dissolves into smoke. */
    public static void vanish(ServerPlayer p) {
        particles(p, ParticleTypes.LARGE_SMOKE, 24, 0.4, 0.02);
        particles(p, ParticleTypes.POOF, 16, 0.5, 0.05);
        sound(p, SoundEvents.FIRE_EXTINGUISH, 0.8f, 0.7f);
    }

    public static void seal(ServerPlayer p) {
        particles(p, ParticleTypes.ENCHANT, 40, 0.6, 0.4);
        sound(p, SoundEvents.AMETHYST_BLOCK_CHIME, 1.0f, 0.6f);
    }

    public static void good(ServerPlayer p) {
        particles(p, ParticleTypes.HAPPY_VILLAGER, 10, 0.5, 0.0);
        sound(p, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f);
    }

    public static void perfect(ServerPlayer p) {
        particles(p, ParticleTypes.TOTEM_OF_UNDYING, 30, 0.5, 0.25);
        sound(p, SoundEvents.PLAYER_LEVELUP, 0.6f, 1.4f);
    }

    public static void fever(ServerPlayer p) {
        particles(p, ParticleTypes.END_ROD, 50, 0.8, 0.15);
        sound(p, SoundEvents.BEACON_ACTIVATE, 0.8f, 1.6f);
    }

    public static void shieldBlock(ServerPlayer p) {
        particles(p, ParticleTypes.ELECTRIC_SPARK, 30, 0.6, 0.2);
        sound(p, SoundEvents.AMETHYST_BLOCK_CHIME, 1.0f, 1.4f);
    }

    /** 言霊衝撃波: knock back and slow hostile mobs around the player. */
    public static int shockwave(ServerPlayer p, double radius) {
        ServerLevel level = p.level();
        List<Mob> mobs = level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(radius), m -> m instanceof Enemy && m.isAlive());
        for (Mob m : mobs) {
            Vec3 d = m.position().subtract(p.position());
            double len = Math.max(0.5, Math.sqrt(d.x * d.x + d.z * d.z));
            m.addDeltaMovement(new Vec3(d.x / len * 1.6, 0.45, d.z / len * 1.6));
            m.needsSync = true;
            m.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 40, 1));
        }
        level.sendParticles(ParticleTypes.SONIC_BOOM, p.getX(), p.getY() + 1.0, p.getZ(), 1, 0, 0, 0, 0);
        level.sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.2, p.getZ(), 40, radius / 3, 0.1, radius / 3, 0.2);
        sound(p, SoundEvents.WARDEN_SONIC_BOOM, 0.6f, 1.5f);
        return mobs.size();
    }

    /** Failed shout: the threatening mobs get a short burst of speed. */
    public static void enrage(ServerPlayer p, double radius) {
        for (LivingEntity m : p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(radius), m -> m instanceof Enemy)) {
            m.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 0));
        }
    }
}
