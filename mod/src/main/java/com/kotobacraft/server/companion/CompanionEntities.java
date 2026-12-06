package com.kotobacraft.server.companion;

import com.kotobacraft.KotobaCraft;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/** Registers {@code kotobacraft:companion} (ユキ). */
public final class CompanionEntities {
    public static final ResourceKey<EntityType<?>> KEY =
            ResourceKey.create(Registries.ENTITY_TYPE, Identifier.fromNamespaceAndPath(KotobaCraft.MOD_ID, "companion"));
    public static EntityType<CompanionEntity> COMPANION;

    private CompanionEntities() {}

    public static void register() {
        if (COMPANION != null) return;
        COMPANION = Registry.register(BuiltInRegistries.ENTITY_TYPE, KEY,
                EntityType.Builder.<CompanionEntity>of(CompanionEntity::new, MobCategory.MISC)
                        .sized(0.6f, 1.8f).eyeHeight(1.62f).clientTrackingRange(10).build(KEY));
        FabricDefaultAttributeRegistry.register(COMPANION, CompanionEntity.createAttributes());
    }
}
