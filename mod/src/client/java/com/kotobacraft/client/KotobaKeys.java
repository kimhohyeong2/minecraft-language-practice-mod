package com.kotobacraft.client;

import com.kotobacraft.KotobaCraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/**
 * Key mappings. Uses {@code InputConstants.KEY_*} named constants: they are compiled per Minecraft version, which
 * matters because 26.2 uses GLFW key codes (H=72) and 26.3 uses SDL scancodes (H=11).
 */
public final class KotobaKeys {
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(KotobaCraft.MOD_ID, "main"));
    public static KeyMapping HEAR;
    public static KeyMapping TALK;
    public static KeyMapping BOOK;
    public static KeyMapping SETTINGS;
    /** 言霊 상점. O is unused in vanilla and differs from Y/J/U above. */
    public static KeyMapping SHOP;

    private KotobaKeys() {}

    public static void register() {
        HEAR = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.kotobacraft.hear", InputConstants.KEY_Y, CATEGORY));
        TALK = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.kotobacraft.talk", InputConstants.UNKNOWN.getValue(), CATEGORY));
        BOOK = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.kotobacraft.book", InputConstants.KEY_J, CATEGORY));
        SETTINGS = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.kotobacraft.settings", InputConstants.KEY_U, CATEGORY));
        SHOP = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.kotobacraft.shop", InputConstants.KEY_O, CATEGORY));
    }

    /** Push-to-talk is optional (hands-free VAD is the default), so it ships unbound to avoid clashing with other mods. */
    public static boolean bound(KeyMapping k) {
        return k != null && !k.isUnbound();
    }

    public static String label(KeyMapping k) {
        return k == null ? "?" : k.getTranslatedKeyMessage().getString().toUpperCase(java.util.Locale.ROOT);
    }
}
