package com.kotobacraft.client.companion;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.server.companion.CompanionEntities;
import com.kotobacraft.server.companion.CompanionEntity;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Renders ユキ with the vanilla player model. Skin: {@code config/kotobacraft/companion_skin.png} (64×64 player skin)
 * if present, otherwise the built-in default skin "sunny" (referenced from the game's own assets, not copied).
 * Arms: slim unless {@code companionSlim=false} in {@code config/kotobacraft.json}.
 */
public final class CompanionRenderer extends HumanoidMobRenderer<CompanionEntity, AvatarRenderState, PlayerModel> {
    private static final Identifier CUSTOM_SKIN = Identifier.fromNamespaceAndPath(KotobaCraft.MOD_ID, "companion/custom_skin");
    private static boolean customTried;
    private static boolean customLoaded;

    private final boolean slim;
    private final PlayerSkin skin;

    public CompanionRenderer(EntityRendererProvider.Context ctx) {
        this(ctx, KotobaCraft.config().companionSlim);
    }

    private CompanionRenderer(EntityRendererProvider.Context ctx, boolean slim) {
        super(ctx, new PlayerModel(ctx.bakeLayer(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER), slim), 0.5f);
        this.slim = slim;
        Identifier asset = Identifier.withDefaultNamespace("entity/player/" + (slim ? "slim" : "wide") + "/sunny");
        Identifier tex = Identifier.withDefaultNamespace("textures/entity/player/" + (slim ? "slim" : "wide") + "/sunny.png");
        this.skin = PlayerSkin.insecure(new ClientAsset.ResourceTexture(asset, tex), null, null,
                slim ? PlayerModelType.SLIM : PlayerModelType.WIDE);
    }

    public static void register() {
        EntityRendererRegistry.register(CompanionEntities.COMPANION, CompanionRenderer::new);
    }

    @Override
    public AvatarRenderState createRenderState() {
        return new AvatarRenderState();
    }

    @Override
    public void extractRenderState(CompanionEntity entity, AvatarRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.skin = skin;
        state.showHat = true;
        state.showJacket = true;
        state.showLeftPants = true;
        state.showRightPants = true;
        state.showLeftSleeve = true;
        state.showRightSleeve = true;
        state.showCape = false;
        state.id = entity.getId();
    }

    @Override
    public Identifier getTextureLocation(AvatarRenderState state) {
        return customSkin() ? CUSTOM_SKIN : skin.body().texturePath();
    }

    /** Loads the optional user skin once (render thread). */
    private static boolean customSkin() {
        if (customTried) return customLoaded;
        customTried = true;
        Path file = FabricLoader.getInstance().getConfigDir().resolve("kotobacraft").resolve("companion_skin.png");
        if (!Files.isRegularFile(file)) return false;
        try (InputStream in = Files.newInputStream(file)) {
            NativeImage img = NativeImage.read(in);
            if (img.getWidth() != 64 || img.getHeight() != 64) {
                KotobaCraft.LOGGER.warn("companion_skin.png must be a 64x64 player skin (got {}x{})", img.getWidth(), img.getHeight());
                img.close();
                return false;
            }
            Minecraft.getInstance().getTextureManager().register(CUSTOM_SKIN, new DynamicTexture(() -> "kotobacraft companion skin", img));
            customLoaded = true;
            KotobaCraft.LOGGER.info("Companion skin loaded from {}", file);
        } catch (Exception e) {
            KotobaCraft.LOGGER.warn("Could not load {}: {}", file, e.toString());
        }
        return customLoaded;
    }
}
