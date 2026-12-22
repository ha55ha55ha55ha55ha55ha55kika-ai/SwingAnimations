package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;

/** Свой хотбар: скруглённая панель, плавно скользящая подсветка выбранного слота. Рисуется вместо ванильного (HotbarMixin). */
public final class HotbarModule extends Module {
    private float shown = -1f;
    private long last;

    public HotbarModule() {
        super("hotbar", "CustomHotbar", "hud");
    }

    public void draw(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null) return;
        var inv = mc.player.getInventory();
        int slot = 20;
        int x = ctx.getScaledWindowWidth() / 2 - slot * 9 / 2;
        int y = ctx.getScaledWindowHeight() - 22;
        int sel = inv.selectedSlot;
        long now = System.currentTimeMillis();
        float k = Math.min(1f, (now - last) / 60f);
        last = now;
        shown = shown < 0f ? sel : shown + (sel - shown) * k;

        Ui.rect(ctx, x - 2, y - 1, slot * 9 + 4, 22, 7, 0xC8101018);
        int glow = java.awt.Color.HSBtoRGB((now % 5000L) / 5000f, 0.6f, 1f) & 0xFFFFFF;
        int sx = x + Math.round(shown * slot);
        Ui.rect(ctx, sx, y, slot, slot, 5, 0x55000000 | glow);
        ctx.fill(sx + 4, y + slot - 1, sx + slot - 4, y + slot, 0xFF000000 | glow);
        for (int i = 0; i < 9; i++) item(ctx, mc, inv.getStack(i), x + i * slot + 2, y + 2);
        ItemStack off = mc.player.getOffHandStack();
        if (!off.isEmpty()) {
            Ui.rect(ctx, x - 28, y - 1, 22, 22, 7, 0xC8101018);
            item(ctx, mc, off, x - 25, y + 2);
        }
    }

    private static void item(DrawContext ctx, MinecraftClient mc, ItemStack st, int x, int y) {
        if (st.isEmpty()) return;
        ctx.drawItem(st, x, y);
        ctx.drawStackOverlay(mc.textRenderer, st, x, y);
    }
}
