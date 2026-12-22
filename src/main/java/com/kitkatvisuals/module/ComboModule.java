package com.kitkatvisuals.module;

import com.kitkatvisuals.event.AttackEvent;
import com.kitkatvisuals.event.EventBus;
import com.kitkatvisuals.gui.Hud;
import com.kitkatvisuals.gui.HudLayout;
import com.kitkatvisuals.gui.Ui;
import com.kitkatvisuals.util.ComboTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;

/** Комбо: сколько твоих ударов подряд. Сбрасывается по паузе или когда получаешь урон. */
public final class ComboModule extends Module {
    private final Setting.Num timeout = add(new Setting.Num("timeout", "Reset after (ms)", 2500f, 800f, 6000f, 100f));
    private final Setting.Num offX = add(new Setting.Num("x", "X offset", -130f, -300f, 300f, 5f));
    private final Setting.Num offY = add(new Setting.Num("y", "Y offset", -10f, -200f, 200f, 5f));
    private final HudLayout.Win win = HudLayout.win("combo");
    private final ComboTracker combo = new ComboTracker();

    public ComboModule() {
        super("combo", "Combo", "hud");
        EventBus.on(AttackEvent.class, e -> {
            if (isEnabled() && e.target() instanceof LivingEntity le && le.hurtTime <= 0) {
                combo.hit(System.currentTimeMillis(), (long) timeout.value);
            }
        });
    }

    @Override
    public void onDisable() { combo.reset(); }

    @Override
    public void tick(MinecraftClient mc) {
        if (mc.player != null && mc.player.hurtTime > 0) combo.reset();
    }

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.hudHidden) return;
        long now = System.currentTimeMillis();
        long limit = (long) timeout.value;
        int n = combo.count(now, limit);
        if (n == 0) {
            if (!HudLayout.editing()) return;
        }
        int w = 56;
        int h = 30;
        int x = ctx.getScaledWindowWidth() / 2 + (int) offX.value;
        int y = ctx.getScaledWindowHeight() / 2 + (int) offY.value;
        float left = n == 0 ? 0f : 1f - (now - combo.lastHit()) / (float) limit;
        float pop = 1f + 0.35f * Math.max(0f, 1f - (now - combo.lastHit()) / 160f);
        int rgb = java.awt.Color.HSBtoRGB(Math.max(0f, 0.33f - n * 0.025f), 0.8f, 1f) | 0xFF000000;

        HudLayout.push(ctx, win);
        Ui.rect(ctx, x, y, w, h, 7, 0xE6101018);
        MatrixStack m = ctx.getMatrices();
        String s = "x" + n;
        m.push();
        m.translate(x + w / 2f, y + 10f, 0f);
        m.scale(1.5f * pop, 1.5f * pop, 1f);
        Hud.text(ctx, s, -Hud.w(s) / 2, -4, rgb);
        m.pop();
        Hud.text(ctx, "COMBO", x + (w - Hud.w("COMBO")) / 2, y + 18, Ui.TEXT_DIM);
        ctx.fill(x + 6, y + h - 3, x + 6 + Math.max(0, Math.round((w - 12) * left)), y + h - 2, rgb);
        HudLayout.pop(ctx, win, x, y, w, h);
    }
}
