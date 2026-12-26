package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.HudLayout;
import com.kitkatvisuals.gui.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;

/** Inventory HUD: три ряда инвентаря (слоты 9..35) прямо на экране. Перетаскивается при открытом чате. */
public final class InventoryHudModule extends Module {
    private final Setting.Bool background = add(new Setting.Bool("background", "Background", false));
    private final Setting.Num offX = add(new Setting.Num("x", "X offset", 0f, -300f, 300f, 2f));
    private final Setting.Num offY = add(new Setting.Num("y", "Y offset", -118f, -250f, 0f, 2f));
    private final HudLayout.Win win = HudLayout.win("inventory_hud");

    public InventoryHudModule() {
        super("inventory_hud", "InventoryHUD", "hud");
    }

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;
        int cell = 18;
        int w = cell * 9 + 4;
        int h = cell * 3 + 4;
        int x = ctx.getScaledWindowWidth() / 2 - w / 2 + (int) offX.value;
        int y = ctx.getScaledWindowHeight() + (int) offY.value;
        HudLayout.push(ctx, win);
        if (background.value) Ui.rect(ctx, x, y, w, h, 6, 0xB00E0F14);
        var inv = mc.player.getInventory();
        for (int i = 0; i < 27; i++) {
            ItemStack st = inv.getStack(9 + i);
            if (st.isEmpty()) continue;
            int sx = x + 3 + (i % 9) * cell;
            int sy = y + 3 + (i / 9) * cell;
            ctx.drawItem(st, sx, sy);
            ctx.drawStackOverlay(mc.textRenderer, st, sx, sy);
        }
        HudLayout.pop(ctx, win, x, y, w, h);
    }
}
