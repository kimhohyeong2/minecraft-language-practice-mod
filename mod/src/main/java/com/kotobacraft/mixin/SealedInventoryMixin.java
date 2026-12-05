package com.kotobacraft.mixin;

import com.kotobacraft.server.ItemUtil;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Inventory.class)
abstract class SealedInventoryMixin {
    @Inject(method = "isUsableForCrafting", at = @At("HEAD"), cancellable = true)
    private static void kotoba$skipSealedIngredient(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (ItemUtil.isSealed(stack)) cir.setReturnValue(false);
    }

    @Inject(method = "pickSlot", at = @At("HEAD"), cancellable = true)
    private void kotoba$lockPickBlock(int slot, CallbackInfo ci) {
        Inventory inventory = (Inventory)(Object)this;
        if (!inventory.player.isCreative() && (ItemUtil.isSealed(inventory.getItem(slot))
                || ItemUtil.isSealed(inventory.getItem(inventory.getSuitableHotbarSlot())))) ci.cancel();
    }
}
