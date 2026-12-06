package com.kotobacraft.client;

import com.kotobacraft.core.lexicon.LexiconEntry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Item icon for a lexicon entry: the item itself, a spawn egg for mobs, or a symbolic item for events. */
public final class Icons {
    private Icons() {}

    public static ItemStack forEntry(LexiconEntry e, String itemIdHint) {
        ItemStack s = stack(itemIdHint);
        if (!s.isEmpty()) return s;
        if (e == null) return new ItemStack(Items.BOOK);
        s = stack(e.icon);
        if (!s.isEmpty()) return s;
        s = stack(e.id);
        if (!s.isEmpty()) return s;
        if ("mob".equals(e.category)) {
            s = stack(e.id + "_spawn_egg");
            if (!s.isEmpty()) return s;
        }
        if (e.id.contains("lucky")) return new ItemStack(Items.CHEST);
        if (e.id.contains("haggle")) return new ItemStack(Items.EMERALD);
        if (e.id.contains("shout")) return new ItemStack(Items.BELL);
        return new ItemStack(Items.BOOK);
    }

    public static ItemStack stack(String id) {
        if (id == null || id.isBlank()) return ItemStack.EMPTY;
        try {
            Identifier rl = Identifier.parse(id);
            if (!BuiltInRegistries.ITEM.containsKey(rl)) return ItemStack.EMPTY;
            Item item = BuiltInRegistries.ITEM.getValue(rl);
            return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
        } catch (Exception ex) {
            return ItemStack.EMPTY;
        }
    }
}
