package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.Hud;
import com.kitkatvisuals.gui.HudLayout;
import com.kitkatvisuals.gui.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.TntEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * TNT-радар: HUD-окно. Если в заданном радиусе зажжён динамит, окно показывает название, количество,
 * время до взрыва ближайшего по таймеру и расстояние до него в метрах. Режим «List» выводит каждый динамит отдельной строкой.
 * Окно можно перетаскивать (откройте чат). Только клиент.
 */
public final class TntRadarModule extends Module {
    private static final float FULL_FUSE = 80f;

    private final Setting.Num radius = add(new Setting.Num("radius", "Radius (m)", 32f, 4f, 128f, 2f));
    private final Setting.Bool list = add(new Setting.Bool("list", "Show each TNT", false));
    private final Setting.Num maxRows = add(new Setting.Num("max_rows", "Max rows", 5f, 1f, 10f, 1f)
            .<Setting.Num>visibleWhen(() -> list.value));

    private final HudLayout.Win win = HudLayout.win("tnt_radar");
    private final List<TntEntity> found = new ArrayList<>();
    private final List<TntEntity> sorted = new ArrayList<>();

    public TntRadarModule() {
        super("tnt_radar", "TntRadar", "hud");
    }

    @Override
    public void onDisable() {
        found.clear();
        sorted.clear();
    }

    @Override
    public void tick(MinecraftClient mc) {
        found.clear();
        if (mc.world == null || mc.player == null) return;
        double r = radius.value;
        found.addAll(mc.world.getEntitiesByClass(TntEntity.class, mc.player.getBoundingBox().expand(r), e -> !e.isRemoved()));
    }

    private static String sec(float ticks, String unit) {
        return String.format(Locale.ROOT, "%.1f", Math.max(0f, ticks) / 20f) + unit;
    }

    private static String meters(double d, String unit) {
        return String.format(Locale.ROOT, "%.1f", d) + " " + unit;
    }

    @Override
    public void renderHud(DrawContext ctx, float td) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.options.hudHidden) return;

        String unitSec = Text.translatableWithFallback("kitkatvisuals.tnt_radar.sec", "s").getString();
        String unitM = Text.translatableWithFallback("kitkatvisuals.tnt_radar.m", "m").getString();

        // собираем живые динамиты, ещё лежащие в радиусе (игрок и динамит двигаются между тиками)
        double r2 = (double) radius.value * radius.value;
        sorted.clear();
        for (TntEntity t : found) {
            if (t.isRemoved()) continue;
            if (mc.player.squaredDistanceTo(t) <= r2) sorted.add(t);
        }

        int count;
        float[] fuses;
        double[] dists;
        if (sorted.isEmpty()) {
            if (!HudLayout.editing()) return;
            // пример в режиме правки HUD
            count = 3;
            fuses = new float[]{52f, 61f, 74f};
            dists = new double[]{14.2, 18.7, 22.0};
        } else {
            sorted.sort((a, b) -> Integer.compare(a.getFuse(), b.getFuse()));
            count = sorted.size();
            int n = list.value ? Math.min(count, (int) maxRows.value) : 1;
            fuses = new float[n];
            dists = new double[n];
            if (list.value) {
                for (int i = 0; i < n; i++) {
                    TntEntity t = sorted.get(i);
                    fuses[i] = t.getFuse() - td;
                    dists[i] = Math.sqrt(mc.player.squaredDistanceTo(t));
                }
            } else {
                // сводка: время ближайшего взрыва и расстояние до самого близкого динамита
                double nearest = Double.MAX_VALUE;
                for (TntEntity t : sorted) nearest = Math.min(nearest, mc.player.squaredDistanceTo(t));
                fuses[0] = sorted.get(0).getFuse() - td;
                dists[0] = Math.sqrt(nearest);
            }
        }

        int rows = fuses.length;
        int w = 128;
        int rowH = 11;
        int h = 24 + rows * rowH + 4;
        int x = ctx.getScaledWindowWidth() - w - 8;
        int y = ctx.getScaledWindowHeight() / 2 - 30;

        HudLayout.push(ctx, win);
        Hud.panel(ctx, x, y, w, h);
        ctx.drawItem(new ItemStack(Items.TNT), x + 4, y + 3);
        Text name = Text.translatableWithFallback("kitkatvisuals.tnt_radar.name", "TNT");
        Hud.text(ctx, name, x + 24, y + 8, Ui.TEXT);
        Hud.textRight(ctx, "x" + count, x + w - 6, y + 8, 0xFFFFD24A);
        ctx.fill(x + 5, y + 21, x + w - 5, y + 22, 0x30FFFFFF);

        for (int i = 0; i < rows; i++) {
            int ry = y + 25 + i * rowH;
            float frac = MathHelper.clamp(fuses[i] / FULL_FUSE, 0f, 1f);
            Hud.text(ctx, sec(fuses[i], unitSec), x + 7, ry, Hud.hpColor(frac));
            Hud.textRight(ctx, meters(dists[i], unitM), x + w - 7, ry, Ui.TEXT_DIM);
        }
        HudLayout.pop(ctx, win, x, y, w, h);
    }
}
