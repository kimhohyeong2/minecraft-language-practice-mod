package com.kotobacraft.server;

import com.kotobacraft.network.KotobaPayloads.ShopBuy;
import com.kotobacraft.network.KotobaPayloads.ShopOffer;
import com.kotobacraft.network.KotobaPayloads.ShopRequest;
import com.kotobacraft.network.KotobaPayloads.ShopState;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

final class ShopCommand {
    private enum Offer {
        BLAZE_ROD("블레이즈 막대", 90, Items.BLAZE_ROD, 1),
        ENDER_PEARL("엔더 진주", 50, Items.ENDER_PEARL, 1),
        ENDER_EYE("엔더의 눈", 100, Items.ENDER_EYE, 1),
        IRON_INGOT("철 주괴", 35, Items.IRON_INGOT, 8),
        DIAMOND("다이아몬드", 65, Items.DIAMOND, 1),
        OBSIDIAN("흑요석", 30, Items.OBSIDIAN, 4),
        COOKED_BEEF("구운 소고기", 15, Items.COOKED_BEEF, 8),
        STRONGHOLD("요새 위치", 120, Level.OVERWORLD, "오버월드", "minecraft:ender_eye"),
        FORTRESS("네더 요새 위치", 100, Level.NETHER, "네더", "minecraft:nether_bricks"),
        END_CITY("엔드 시티 위치", 150, Level.END, "엔드", "minecraft:purpur_block");

        final String id = name().toLowerCase(Locale.ROOT);
        final String label;
        final int price;
        final Item item;
        final int count;
        final ResourceKey<Level> dimension;
        final String dimensionName;
        /** Icon item id for locate offers (item offers use their own item). */
        final String icon;

        Offer(String name, int price, Item item, int count) {
            this.label = name + " " + count + "개";
            this.price = price;
            this.item = item;
            this.count = count;
            this.dimension = null;
            this.dimensionName = null;
            this.icon = null;
        }

        Offer(String name, int price, ResourceKey<Level> dimension, String dimensionName, String icon) {
            this.label = name;
            this.icon = icon;
            this.price = price;
            this.dimension = dimension;
            this.dimensionName = dimensionName;
            this.item = null;
            this.count = 0;
        }
    }

    private static final String[] DIRECTIONS = {"북쪽", "북동쪽", "동쪽", "남동쪽", "남쪽", "남서쪽", "서쪽", "북서쪽"};

    /** Outcome of one purchase attempt; {@code message} is shown in chat (command) or in the shop screen (GUI). */
    record BuyResult(boolean ok, String message) {}

    static void register(Function<UUID, KotobaServer.PlayerSession> sessions,
                         BiConsumer<ServerPlayer, KotobaServer.PlayerSession> saveAndSync) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> dispatcher.register(Commands.literal("kotoba")
                .then(Commands.literal("shop").executes(c -> run(c.getSource(), null, sessions, saveAndSync)))
                .then(Commands.literal("buy").then(Commands.argument("id", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(Arrays.stream(Offer.values()).map(o -> o.id), b))
                        .executes(c -> run(c.getSource(), StringArgumentType.getString(c, "id"), sessions, saveAndSync))))));
        // GUI (ShopScreen): same offer list and purchase logic as the commands, validated here on the server.
        ServerPlayNetworking.registerGlobalReceiver(ShopRequest.TYPE, (payload, ctx) -> sendState(ctx.player(), sessions, null));
        ServerPlayNetworking.registerGlobalReceiver(ShopBuy.TYPE, (payload, ctx) -> {
            ServerPlayer p = ctx.player();
            BuyResult r = buy(p, payload.offerId(), sessions, saveAndSync);
            sendState(p, sessions, (r.ok() ? "✔ " : "✖ ") + r.message());
        });
    }

    private static void sendState(ServerPlayer p, Function<UUID, KotobaServer.PlayerSession> sessions, String message) {
        if (!ServerPlayNetworking.canSend(p, ShopState.TYPE)) return;
        var session = sessions.apply(p.getUUID());
        long points = session == null ? 0 : session.state.points();
        List<ShopOffer> offers = new ArrayList<>();
        for (Offer o : Offer.values()) {
            boolean here = o.dimension == null || p.level().dimension().equals(o.dimension);
            String icon = o.item != null ? BuiltInRegistries.ITEM.getKey(o.item).toString() : o.icon;
            offers.add(new ShopOffer(o.id, o.label, o.price, o.dimension != null, icon, o.count, here,
                    o.dimension == null ? "" : o.dimensionName));
        }
        if (message == null) {
            if (!WorldToggle.enabled()) message = "이 월드에서는 언령 상점이 꺼져 있어요.";
            else if (session == null) message = "학습 기록을 불러오는 중이에요. 잠시 후 다시 열어 주세요.";
        }
        ServerPlayNetworking.send(p, new ShopState((int) Math.min(Integer.MAX_VALUE, points), offers, message == null ? "" : message));
    }

    private static int run(CommandSourceStack src, String id, Function<UUID, KotobaServer.PlayerSession> sessions,
                           BiConsumer<ServerPlayer, KotobaServer.PlayerSession> saveAndSync) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return fail(src, "플레이어만 사용할 수 있어요.");
        if (id == null) {
            if (!WorldToggle.enabled()) return fail(src, "이 월드에서는 언령 상점이 꺼져 있어요.");
            var session = sessions.apply(p.getUUID());
            if (session == null) return fail(src, "학습 기록을 불러오는 중이에요. 잠시 후 다시 시도해 주세요.");
            StringBuilder menu = new StringBuilder("[言霊] 언령 상점 · 잔액 ").append(session.state.points())
                    .append("포인트\n학습으로 얻은 언령 XP 1당 1포인트를 받아요.\n구매 방법  /kotoba buy <상품 ID>  (O키로 상점 화면도 열 수 있어요)");
            for (Offer o : Offer.values()) {
                menu.append("\n").append(o.label).append(" · ").append(o.price).append("포인트 · ").append(o.id);
                if (o.dimension != null) menu.append(" (").append(o.dimensionName).append(" 전용)");
            }
            p.sendSystemMessage(Component.literal(menu.toString()));
            return 1;
        }
        BuyResult r = buy(p, id, sessions, saveAndSync);
        if (!r.ok()) return fail(src, r.message());
        p.sendSystemMessage(Component.literal("[言霊] " + r.message()));
        return 1;
    }

    /** Shared purchase logic for /kotoba buy and the ShopBuy packet. All checks happen server-side. */
    static BuyResult buy(ServerPlayer p, String id, Function<UUID, KotobaServer.PlayerSession> sessions,
                         BiConsumer<ServerPlayer, KotobaServer.PlayerSession> saveAndSync) {
        if (!WorldToggle.enabled()) return new BuyResult(false, "이 월드에서는 언령 상점이 꺼져 있어요.");
        var session = sessions.apply(p.getUUID());
        if (session == null) return new BuyResult(false, "학습 기록을 불러오는 중이에요. 잠시 후 다시 시도해 주세요.");
        var state = session.state;
        Offer offer = Arrays.stream(Offer.values()).filter(o -> o.id.equals(id)).findFirst().orElse(null);
        if (offer == null) return new BuyResult(false, "상품 ID를 확인해 주세요. 목록은 /kotoba shop 에서 볼 수 있어요.");
        if (offer.dimension != null && !p.level().dimension().equals(offer.dimension)) {
            return new BuyResult(false, offer.label + " 정보는 " + offer.dimensionName + "에서만 살 수 있어요.");
        }
        if (state.points() < offer.price) return new BuyResult(false, "포인트가 부족해요. 가격 " + offer.price + " · 잔액 " + state.points());
        ItemStack stack = offer.item == null ? ItemStack.EMPTY : new ItemStack(offer.item, offer.count);
        if (!stack.isEmpty() && p.getInventory().getFreeSlot() < 0) {
            int room = 0;
            for (ItemStack held : p.getInventory().getNonEquipmentItems()) {
                if (ItemStack.isSameItemSameComponents(held, stack)) room += held.getMaxStackSize() - held.getCount();
            }
            if (room < stack.getCount()) return new BuyResult(false, "인벤토리 공간이 부족해요. 자리를 비운 뒤 다시 시도해 주세요.");
        }
        String result = offer.label;
        if (offer.dimension != null) {
            BlockPos origin = p.blockPosition();
            BlockPos pos = locate(p.level(), origin, offer);
            if (pos == null) return new BuyResult(false, "탐색 범위에서 구조물을 찾지 못했어요. 포인트는 그대로예요.");
            int dx = pos.getX() - origin.getX(), dz = pos.getZ() - origin.getZ();
            String direction = DIRECTIONS[Math.floorMod(Math.round(Math.atan2(dx, -dz) / (Math.PI / 4)), 8)];
            result += dx == 0 && dz == 0 ? " · 바로 이곳" : " · " + direction + " 약 " + Math.round(Math.hypot(dx, dz)) + "블록";
            result += " (X " + pos.getX() + ", Z " + pos.getZ() + ")";
        }
        if (!state.spendPoints(offer.price)) return new BuyResult(false, "포인트가 부족해요.");
        if (!stack.isEmpty()) p.getInventory().add(stack);
        saveAndSync.accept(p, session);
        return new BuyResult(true, result + " · " + offer.price + "포인트 사용 · 잔액 " + state.points());
    }

    private static BlockPos locate(ServerLevel level, BlockPos origin, Offer offer) {
        if (offer == Offer.STRONGHOLD) return level.findNearestMapStructure(StructureTags.EYE_OF_ENDER_LOCATED, origin, 100, false);
        // Vanilla has no fortress or end city structure tag. Use the same generator lookup as /locate.
        var key = offer == Offer.FORTRESS ? BuiltinStructures.FORTRESS : BuiltinStructures.END_CITY;
        var structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(key);
        if (structure.isEmpty()) return null;
        var found = level.getChunkSource().getGenerator().findNearestMapStructure(level, HolderSet.direct(structure.get()), origin, 100, false);
        return found == null ? null : found.getFirst();
    }

    private static int fail(CommandSourceStack src, String message) {
        src.sendFailure(Component.literal("[言霊] " + message));
        return 0;
    }
}
