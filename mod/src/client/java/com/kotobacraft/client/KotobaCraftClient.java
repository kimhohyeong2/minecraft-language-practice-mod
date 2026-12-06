package com.kotobacraft.client;

import com.kotobacraft.KotobaCraft;
import com.kotobacraft.client.ui.ChallengeHud;
import com.kotobacraft.client.ui.KotobaBookScreen;
import com.kotobacraft.client.ui.KotobaSettingsScreen;
import com.kotobacraft.client.ui.ShopScreen;
import com.kotobacraft.client.voice.SpeechService;
import com.kotobacraft.core.srs.MasteryRecord;
import com.kotobacraft.core.srs.PlayerKotobaState;
import com.kotobacraft.network.KotobaPayloads;
import com.kotobacraft.server.ItemUtil;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Client entrypoint: keys, HUD, screens, networking, tooltips, sidecar lifecycle. */
public class KotobaCraftClient implements ClientModInitializer {
    private static boolean pttWasDown;
    private static int autoLexiconTicks;
    /** The connected server runs KotobaCraft and told us its per-world on/off state. */
    public static volatile boolean worldKnown;
    public static volatile boolean worldCanToggle;

    public static void requestWorldEnabled(boolean on) {
        if (ClientPlayNetworking.canSend(KotobaPayloads.SetWorldEnabled.TYPE)) ClientPlayNetworking.send(new KotobaPayloads.SetWorldEnabled(on));
    }
    private static int idleTicks;

    @Override
    public void onInitializeClient() {
        KotobaKeys.register();
        SpeechService.get().recorder().configure(KotobaCraft.config().micDevice, KotobaCraft.config().micSensitivity);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(KotobaCraft.MOD_ID, "challenge"), new ChallengeHud());
        com.kotobacraft.client.companion.CompanionRenderer.register(); // companion ユキ (N1)

        ClientPlayNetworking.registerGlobalReceiver(KotobaPayloads.ChallengeStart.TYPE, (p, ctx) -> ChallengeController.onStart(p));
        ClientPlayNetworking.registerGlobalReceiver(KotobaPayloads.ChallengeEnd.TYPE, (p, ctx) -> ChallengeController.onEnd(p));
        ClientPlayNetworking.registerGlobalReceiver(KotobaPayloads.StateSync.TYPE, (p, ctx) -> {
            try {
                ClientState.set(PlayerKotobaState.fromJson(p.json()));
            } catch (Exception e) {
                KotobaCraft.LOGGER.warn("Bad state sync: {}", e.toString());
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(KotobaPayloads.ShopState.TYPE, (p, ctx) -> ShopScreen.onState(p));
        ClientPlayNetworking.registerGlobalReceiver(KotobaPayloads.WorldStatus.TYPE, (p, ctx) -> {
            worldKnown = true;
            worldCanToggle = p.canToggle();
            com.kotobacraft.server.WorldToggle.setMirror(p.enabled());
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            sendSettings();
            SpeechService.get().ensureSidecar();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            worldKnown = false;
            worldCanToggle = false;
            ChallengeController.reset();
            ClientState.set(null);
        });
        ClientTickEvents.END_CLIENT_TICK.register(KotobaCraftClient::tick);
        // --- Companion conversation practice (N2): speech bubble + reactions ---
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(KotobaCraft.MOD_ID, "companion_speech"),
                new com.kotobacraft.client.companion.CompanionSpeechHud());
        ClientPlayNetworking.registerGlobalReceiver(KotobaPayloads.CompanionSay.TYPE,
                (p, ctx) -> com.kotobacraft.client.companion.CompanionSpeechHud.onSay(p));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> com.kotobacraft.client.companion.CompanionSpeechHud.tick());
        ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> com.kotobacraft.client.companion.CompanionSpeechHud.reset());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> SpeechService.get().shutdown());
        ItemTooltipCallback.EVENT.register((stack, ctx, flag, lines) -> {
            if (ItemUtil.isSealed(stack)) {
                lines.add(Component.literal("言霊の封印 · 봉인됨 — 봉인 슬롯을 클릭하거나 손에 들고 이름을 말하세요").withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            String id = ItemUtil.id(stack);
            var entry = KotobaCraft.lexicon().get(id);
            if (entry != null && entry.hasJa()) {
                MasteryRecord r = ClientState.get().peek(id);
                int lvl = r == null ? 0 : r.level;
                String stars = "★".repeat(lvl) + "☆".repeat(5 - lvl);
                lines.add(Component.literal("言霊 " + stars + " " + entry.jaHeadline() + "（" + entry.ja.kana + "）").withStyle(ChatFormatting.GOLD));
            }
        });
    }

    public static void sendSettings() {
        if (ClientPlayNetworking.canSend(KotobaPayloads.ClientSettings.TYPE)) {
            ClientPlayNetworking.send(new KotobaPayloads.ClientSettings(KotobaCraft.config().toJson()));
        }
    }

    private static void tick(Minecraft mc) {
        SpeechService.get().tick();
        while (KotobaKeys.BOOK.consumeClick()) mc.gui.setScreen(new KotobaBookScreen());
        while (KotobaKeys.SETTINGS.consumeClick()) mc.gui.setScreen(new KotobaSettingsScreen(null));
        while (KotobaKeys.SHOP.consumeClick()) mc.gui.setScreen(new ShopScreen(null));
        while (KotobaKeys.HEAR.consumeClick()) ChallengeController.hearNative();
        if (worldKnown && !AutoLexicon.done() && ++autoLexiconTicks % 200 == 1 && SpeechService.get().client().isOnline()) AutoLexicon.ensure();
        boolean ptt = KotobaKeys.TALK.isDown();
        ChallengeController.tick(ptt, pttWasDown);
        pttWasDown = ptt;

        // Release the microphone when idle so the OS mic indicator turns off.
        // Keep the mic open while playing in a world where KotobaCraft is on: closing and reopening the
        // input line between challenges can leave it silent on some systems (macOS).
        boolean busy = ChallengeController.current() != null
                || (worldKnown && com.kotobacraft.server.WorldToggle.enabled())
                || mc.gui.screen() instanceof KotobaBookScreen || mc.gui.screen() instanceof KotobaSettingsScreen;
        idleTicks = busy ? 0 : idleTicks + 1;
        if (idleTicks == 100 && SpeechService.get().recorder().isOpen()) SpeechService.get().recorder().close();
    }
}
