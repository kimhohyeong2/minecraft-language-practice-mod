package com.kotobacraft.client.ui;

import com.kotobacraft.client.Icons;
import com.kotobacraft.network.KotobaPayloads;
import com.kotobacraft.network.KotobaPayloads.ShopOffer;
import com.kotobacraft.network.KotobaPayloads.ShopState;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 言霊 상점 (O key, or the button in 言霊設定): spend study points without typing /kotoba buy.
 * The server owns the offer list, the balance and every check; this screen only shows {@link ShopState} and sends
 * {@link KotobaPayloads.ShopBuy}.
 */
public final class ShopScreen extends Screen {
    /** Last state received from the server (kept so reopening shows something immediately). */
    private static volatile ShopState latest;

    private final Screen parent;
    private int px, py, pw, ph, cols, cellW;
    private static final int CELL_H = 24;
    private boolean waiting;
    private final List<ItemStack> icons = new ArrayList<>();

    public ShopScreen(Screen parent) {
        super(Component.literal("言霊 상점"));
        this.parent = parent;
    }

    /** Called from the client receiver (client thread). */
    public static void onState(ShopState state) {
        latest = state;
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.gui.screen() instanceof ShopScreen s) s.refresh();
    }

    private static boolean serverHasShop() {
        return ClientPlayNetworking.canSend(KotobaPayloads.ShopRequest.TYPE);
    }

    @Override
    protected void init() {
        if (!waiting && latest == null && serverHasShop()) {
            waiting = true;
            ClientPlayNetworking.send(new KotobaPayloads.ShopRequest());
        } else if (latest != null && !waiting && serverHasShop()) {
            // refresh balance / dimension flags in the background; keep showing the cached state meanwhile
            ClientPlayNetworking.send(new KotobaPayloads.ShopRequest());
        }
        layoutWidgets();
    }

    private void refresh() {
        waiting = false;
        clearWidgets();
        layoutWidgets();
    }

    private void layoutWidgets() {
        ShopState st = latest;
        List<ShopOffer> offers = st == null ? List.of() : st.offers();
        cols = width >= 340 ? 2 : 1;
        pw = Math.min(width - 12, cols == 2 ? 400 : 220);
        cellW = (pw - 20 - (cols - 1) * 6) / cols;
        int rows = Math.max(1, (offers.size() + cols - 1) / cols);
        ph = Math.min(height - 12, 30 + rows * (CELL_H + 2) + 54);
        px = (width - pw) / 2;
        py = (height - ph) / 2;

        icons.clear();
        int points = st == null ? 0 : st.points();
        for (int i = 0; i < offers.size(); i++) {
            ShopOffer o = offers.get(i);
            icons.add(Icons.stack(o.itemId()));
            int cx = cellX(i), cy = cellY(i);
            if (cy + CELL_H > py + ph - 52) continue; // tiny window: skip what does not fit
            Button buy = Button.builder(Component.literal("구매"), b -> buy(o))
                    .bounds(cx + cellW - 38, cy + 3, 34, 18).build();
            String why = null;
            if (!o.available()) why = o.dimensionName() + "에서만 살 수 있어요. 지금 있는 차원에서는 구매할 수 없어요.";
            else if (points < o.price()) why = "포인트가 " + (o.price() - points) + " 부족해요. 일본어 챌린지를 통과하면 포인트가 쌓여요.";
            buy.active = why == null && !waiting;
            String tip = why != null ? why
                    : o.locate() ? o.price() + "포인트로 가장 가까운 " + o.label().replace(" 위치", "") + "의 방향과 거리를 알려 줘요."
                    : o.price() + "포인트로 " + o.label() + "를 받아요.";
            buy.setTooltip(Tooltip.create(Component.literal(tip)));
            addRenderableWidget(buy);
        }
        addRenderableWidget(Button.builder(Component.literal("닫기"), b -> onClose())
                .bounds(px + pw / 2 - 50, py + ph - 26, 100, 18).build());
    }

    private int cellX(int i) {
        return px + 10 + (i % cols) * (cellW + 6);
    }

    private int cellY(int i) {
        return py + 26 + (i / cols) * (CELL_H + 2);
    }

    private void buy(ShopOffer o) {
        if (waiting || !serverHasShop()) return;
        waiting = true;
        ClientPlayNetworking.send(new KotobaPayloads.ShopBuy(o.id()));
        clearWidgets();
        layoutWidgets();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        super.extractBackground(g, mouseX, mouseY, partial);
        KotobaDraw.panel(g, px, py, pw, ph, KotobaDraw.CONTAINER);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
        ShopState st = latest;
        Font f = font;
        g.text(f, "言霊 상점", px + 10, py + 9, 0xFF404040, false);
        String bal = st == null ? "" : "잔액 " + st.points() + " 포인트";
        g.text(f, bal, px + pw - 10 - f.width(bal), py + 9, 0xFF8A6500, false);

        if (st != null) {
            List<ShopOffer> offers = st.offers();
            for (int i = 0; i < offers.size() && i < icons.size(); i++) {
                ShopOffer o = offers.get(i);
                int cx = cellX(i), cy = cellY(i);
                if (cy + CELL_H > py + ph - 52) continue;
                boolean ok = o.available() && st.points() >= o.price();
                KotobaDraw.inset(g, cx, cy, cellW, CELL_H, ok ? 0xFFB4B4B4 : 0xFF9C9C9C);
                g.item(icons.get(i), cx + 4, cy + 4);
                int tx = cx + 24, maxW = cellW - 24 - 42;
                g.text(f, f.plainSubstrByWidth(o.label(), maxW), tx, cy + 3, o.available() ? 0xFF202020 : 0xFF606060, false);
                String price = o.price() + "P" + (o.available() ? "" : " · " + o.dimensionName() + " 전용");
                g.text(f, f.plainSubstrByWidth(price, maxW), tx, cy + 13, st.points() >= o.price() ? 0xFF8A6500 : 0xFFA02020, false);
            }
        }

        String msg;
        int color = 0xFF404040;
        if (!serverHasShop()) msg = "이 서버에는 KotobaCraft가 없어서 상점을 쓸 수 없어요.";
        else if (st == null) msg = "상점 정보를 불러오는 중…";
        else if (waiting) msg = "처리 중…";
        else if (!st.lastMessage().isEmpty()) {
            msg = st.lastMessage();
            if (msg.startsWith("✔")) color = 0xFF1F7A1F;
            else if (msg.startsWith("✖")) color = 0xFFA02020;
        } else msg = "일본어 챌린지를 통과하면 언령 XP 1당 1포인트가 쌓여요.";
        // purchase results (e.g. structure direction + coordinates) can be long: wrap onto a second line
        int my = py + ph - 50;
        String first = f.plainSubstrByWidth(msg, pw - 20);
        if (first.length() < msg.length()) {
            int cut = first.lastIndexOf(' ');
            if (cut > first.length() / 2) first = first.substring(0, cut);
        }
        g.text(f, first, px + 10, my, color, false);
        String rest = msg.substring(first.length()).strip();
        if (!rest.isEmpty()) g.text(f, f.plainSubstrByWidth(rest, pw - 20), px + 10, my + 10, color, false);
        super.extractRenderState(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
