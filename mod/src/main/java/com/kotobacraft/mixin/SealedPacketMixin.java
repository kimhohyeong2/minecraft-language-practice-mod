package com.kotobacraft.mixin;

import com.kotobacraft.server.ItemUtil;
import com.kotobacraft.server.KotobaServer;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class SealedPacketMixin {
    @Shadow public ServerPlayer player;

    // Hook after vanilla has dispatched onto the server thread, before any inventory mutation.
    @Inject(method = "handleContainerClick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/game/ServerboundContainerClickPacket;containerId()I",
            ordinal = 0), cancellable = true)
    private void kotoba$lockSlot(ServerboundContainerClickPacket packet, CallbackInfo ci) {
        var menu = player.containerMenu;
        if (player.isCreative() || packet.containerId() != menu.containerId) return;
        java.util.List<ItemStack> touched = new java.util.ArrayList<>();
        int slot = packet.slotNum();
        if (slot >= 0 && slot < menu.slots.size()) touched.add(menu.getSlot(slot).getItem());
        if (packet.containerInput() == ContainerInput.SWAP) {
            int button = packet.buttonNum();
            if (Inventory.isHotbarSlot(button) || button == Inventory.SLOT_OFFHAND) touched.add(player.getInventory().getItem(button));
        }
        touched.add(menu.getCarried());
        for (ItemStack st : touched) {
            if (KotobaServer.blockMove(player, st, false)) {
                menu.sendAllDataToRemote();
                ci.cancel();
                return;
            }
        }
    }

    @Inject(method = "handlePlayerAction", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket;getAction()Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;"),
            cancellable = true)
    private void kotoba$lockHand(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (player.isCreative()) return;
        boolean blocked = switch (packet.getAction()) {
            case SWAP_ITEM_WITH_OFFHAND -> KotobaServer.blockMove(player, player.getMainHandItem(), false)
                    || KotobaServer.blockMove(player, player.getOffhandItem(), false);
            case DROP_ITEM, DROP_ALL_ITEMS -> KotobaServer.blockMove(player, player.getMainHandItem(), false);
            case STAB -> KotobaServer.blockMove(player, player.getMainHandItem(), true);
            default -> false;
        };
        if (blocked) {
            player.inventoryMenu.sendAllDataToRemote();
            ci.cancel();
        }
    }
}
