package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.Hud;
import com.kitkatvisuals.gui.HudLayout;
import com.kitkatvisuals.gui.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/** Сколько тотемов в инвентаре (вместе с левой рукой). Окно перетаскивается при открытом чате. */
public final class TotemCounterModule extends Module {
    private final Setting.Num offX = add(new Setting.Num("x", "X offset", 100f, -300f, 300f, 5f));
    private final Setting.Num offY = add(new Setting.Num("y", "Y offset", -40f, -200f, 200f, 5f));
    private final HudLayout.Win win = HudLayout.win("totem_counter");

    public TotemCounterModule() {
        super("totem_counter", "TotemCounter", "hud");
    }

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;
        int n = 0;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack st = inv.getStack(i);
            if (st.isOf(Items.TOTEM_OF_UNDYING)) n += st.getCount();
        }
        int w = 42;
        int h = 22;
        int x = ctx.getScaledWindowWidth() / 2 + (int) offX.value;
        int y = ctx.getScaledWindowHeight() / 2 + (int) offY.value;
        // при нуле тотемов рамка пульсирует красным
        int pulse = (int) (90 + 80 * Math.sin(System.currentTimeMillis() / 160.0));
        HudLayout.push(ctx, win);
        Ui.rect(ctx, x, y, w, h, 7, 0xE6101018);
        if (n == 0) Ui.outline(ctx, x, y, w, h, 7, (pulse << 24) | 0xFF3030);
        ctx.drawItem(new ItemStack(Items.TOTEM_OF_UNDYING), x + 3, y + 3);
        Hud.text(ctx, Integer.toString(n), x + 24, y + 7, n == 0 ? 0xFFFF5555 : n == 1 ? 0xFFFFD24A : 0xFFFFFFFF);
        HudLayout.pop(ctx, win, x, y, w, h);
    }
}
