package com.kotobacraft.mixin;

import com.kotobacraft.server.KotobaServer;
import net.minecraft.advancements.triggers.FishingRodHookedTrigger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import java.util.Collection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FishingRodHookedTrigger.class)
abstract class FishingCatchMixin {
    @Inject(method = "trigger", at = @At("HEAD"))
    private void kotoba$onCatch(ServerPlayer player, ItemStack rod, FishingHook hook,
                               Collection<ItemStack> loot, CallbackInfo ci) {
        if (!loot.isEmpty()) KotobaServer.maybeLucky(player);
    }
}
