package com.kotobacraft.server;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.HashMap;
import java.util.Map;

/** Item helpers shared by server logic and client rendering. */
public final class ItemUtil {
    public static final String SEAL_KEY = "kotobacraft_sealed";

    private ItemUtil() {}

    public static String id(ItemStack stack) {
        return stack == null || stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** Sealed and the mod is on in this world (sealed items behave normally where KotobaCraft is switched off). */
    public static boolean isLocked(ItemStack stack) {
        return WorldToggle.enabled() && isSealed(stack);
    }

    public static boolean isSealed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData d = stack.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBooleanOr(SEAL_KEY, false);
    }

    public static void setSealed(ItemStack stack, boolean sealed) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (sealed) tag.putBoolean(SEAL_KEY, true);
            else tag.remove(SEAL_KEY);
        });
    }

    /** "Valuable" gear protected by the SEAL option. */
    public static boolean isValuable(ItemStack stack) {
        return stack.isEnchanted() || id(stack).contains("netherite");
    }

    public static Map<String, Integer> countAll(Inventory inv) {
        Map<String, Integer> out = new HashMap<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) out.merge(id(s), s.getCount(), Integer::sum);
        }
        return out;
    }
}
