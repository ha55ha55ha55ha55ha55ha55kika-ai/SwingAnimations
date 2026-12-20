package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.Hud;
import com.kitkatvisuals.gui.NavCard;
import com.kitkatvisuals.link.FriendLink;
import com.kitkatvisuals.render.Batch;
import com.kitkatvisuals.render.Projection;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import org.joml.Matrix4f;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * «Метки друзей»: метка, поставленная тобой или другом (клавиша или /friend mark), видна всем друзьям,
 * которые сейчас с модом на том же сервере и в том же измерении. Рисуется на экране (сквозь стены) и на мини-карте.
 * Также держит настройку «Делиться координатами» для /pronoob.
 */
public final class FriendMarksModule extends Module implements WaypointSource {
    public final Setting.Bool shareCoords;
    public final Setting.Bool showNames;
    public final Setting.Bool showDistance;
    public final Setting.Bool onMinimap;
    public final Setting.Bool showHelp;
    public final Setting.Bool helpNav;
    private static final int HELP_RGB = 0xFF5555;
    private long hpAt;
    private final Map<String, float[]> hpMap = new HashMap<>();
    private final float[] scr = new float[4];

    public FriendMarksModule() {
        super("friend_marks", "Метки друзей", "hud");
        shareCoords = add(new Setting.Bool("share_coords", "Делиться координатами (/pronoob)", true));
        showNames = add(new Setting.Bool("show_names", "Ник и подпись", true));
        showDistance = add(new Setting.Bool("show_distance", "Расстояние", true));
        onMinimap = add(new Setting.Bool("minimap", "Показывать на мини-карте", true));
        showHelp = add(new Setting.Bool("help", "Метки помощи друзей", true));
        helpNav = add(new Setting.Bool("help_nav", "Карточка навигации к метке помощи", true));
        this.enabled = true;        // включён по умолчанию (сохранённый конфиг это перекроет)
    }

    @Override
    public boolean wantsWorldRender() {
        return isEnabled();         // нужно, чтобы Projection получал матрицы камеры
    }

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden || !Projection.valid()) return;
        if (showHelp.value) {
            List<FriendLink.Help> helps = FriendLink.helpsHere(mc);
            if (!helps.isEmpty()) {
                if (helpNav.value) NavCard.show(ctx, helpWaypoints(mc, helps), tickDelta);
                drawHelpLabels(ctx, mc, helps, ctx.getScaledWindowWidth(), ctx.getScaledWindowHeight());
            }
        }
        List<FriendLink.Mark> list = FriendLink.marksHere(mc);
        if (list.isEmpty()) return;

        TextRenderer tr = mc.textRenderer;
        int w = ctx.getScaledWindowWidth();
        int h = ctx.getScaledWindowHeight();
        float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 300.0);
        for (FriendLink.Mark m : list) {
            int mode = Projection.projectOrEdge(m.x(), m.y(), m.z(), scr, w, h, EDGE);
            if (mode == 0) continue;
            int sx = Math.round(scr[0]);
            int sy = Math.round(scr[1]);
            int rgb = 0xFF000000 | FriendLink.colorFor(m.ownerName());
            long dist = Math.round(Projection.distance(m.x(), m.y(), m.z()));

            // название: если задано, оно главное, ник владельца уходит во вторую строку
            String who = m.mine() ? "Я" : m.ownerName();
            boolean named = !m.label().isEmpty();
            String line1 = showNames.value ? (named ? m.label() : who) : "";
            String line2 = (showNames.value && named ? who : "") + (showDistance.value
                    ? ((showNames.value && named ? " · " : "") + dist + " m") : "");

            if (mode == 1) {
                diamond(ctx, sx, sy, rgb, R + (int) (pulse * 1.5f));
                plate(ctx, tr, line1, sx, sy - R - 14, rgb, true);
                plate(ctx, tr, line2, sx, sy + R + 4, 0xFFD6D6DE, false);
            } else {
                float ang = scr[2];
                diamond(ctx, sx, sy, rgb, R - 2);
                arrow(ctx, sx, sy, ang, rgb);
                boolean below = sy < h / 2;                       // подпись уводим внутрь экрана
                int ty = below ? sy + R + 5 : sy - R - 22;
                plate(ctx, tr, line1, clampX(tr, line1, sx, w), ty, rgb, true);
                plate(ctx, tr, line2, clampX(tr, line2, sx, w), ty + 11, 0xFFD6D6DE, false);
            }
        }
    }

    // ---------------------------------------------------------------- метки помощи

    /** Здоровье зовущего на помощь: у игрока, загруженного в мир, живое значение, иначе то, что пришло с реле (раз в ~3 с). {hp, maxHp}. */
    private float[] hpOf(MinecraftClient mc, FriendLink.Help h) {
        long now = System.currentTimeMillis();
        if (now - hpAt >= 50) {
            hpMap.clear();
            hpAt = now;
        }
        return hpMap.computeIfAbsent(h.id(), k -> {
            if (mc.world != null) {
                for (Entity e : mc.world.getEntities()) {
                    if (e instanceof PlayerEntity p && !p.isRemoved() && p.getUuid().equals(h.owner())) {
                        return new float[]{p.getHealth(), p.getMaxHealth()};
                    }
                }
            }
            return new float[]{h.hp(), h.maxHp()};
        });
    }

    private static String hpText(float[] v) {
        return v[1] <= 0f ? "HP ?" : "HP " + Math.round(v[0]) + "/" + Math.round(v[1]);
    }

    private static int hpColor(float[] v) {
        float f = v[1] <= 0f ? 1f : v[0] / v[1];
        return f >= 0.6f ? 0xFF55FF55 : f >= 0.3f ? 0xFFFFFF55 : 0xFFFF5555;
    }

    private List<WaypointSource.Waypoint> helpWaypoints(MinecraftClient mc, List<FriendLink.Help> helps) {
        List<WaypointSource.Waypoint> out = new ArrayList<>();
        for (FriendLink.Help h : helps) {
            out.add(new WaypointSource.Waypoint(h.x(), h.y(), h.z(), "Помощь: " + h.ownerName() + "  " + hpText(hpOf(mc, h)), HELP_RGB, false));
        }
        return out;
    }

    private void drawHelpLabels(DrawContext ctx, MinecraftClient mc, List<FriendLink.Help> helps, int sw, int sh) {
        for (FriendLink.Help h : helps) {
            if (!Projection.project(h.x(), h.y() + 2, h.z(), scr, sw, sh)) continue;
            int px = Math.round(scr[0]);
            int py = Math.round(scr[1]);
            float[] hp = hpOf(mc, h);
            int d = Math.round((float) Projection.distance(h.x(), h.y(), h.z()));
            String l1 = "Помощь: " + h.ownerName();
            String l2 = hpText(hp) + "  " + d + " м";
            int tw = Math.max(Hud.w(l1), Hud.w(l2)) + 18;
            int x = px - tw / 2;
            int y = py - 36;
            Hud.chip(ctx, x, y, tw, 30);
            Hud.text(ctx, l1, x + 9, y + 4, 0xFFFF7777);
            Hud.text(ctx, l2, x + 9, y + 15, hpColor(hp));
            float frac = hp[1] <= 0f ? 1f : Math.max(0f, Math.min(1f, hp[0] / hp[1]));   // полоса здоровья по нижнему краю
            ctx.fill(x + 9, y + 26, x + tw - 9, y + 28, 0x66000000);
            ctx.fill(x + 9, y + 26, x + 9 + Math.round((tw - 18) * frac), y + 28, hpColor(hp));
            ctx.fill(px - 1, py - 4, px + 1, py, 0xFF000000 | HELP_RGB);
        }
    }

    /** Вертикальный луч света от точки вызова вверх (как маяк ивентов), красный. */
    @Override
    public void render(RenderContext c) {
        if (!showHelp.value) return;
        List<FriendLink.Help> helps = FriendLink.helpsHere(c.mc);
        if (helps.isEmpty()) return;
        float pulse = 0.8f + 0.2f * (float) Math.sin(c.now / 350.0);
        Matrix4f m = c.m;
        Batch.begin(true, true);
        Batch b = Batch.triangles();
        double r = 0.22;
        double hgt = 48;
        for (FriendLink.Help h : helps) {
            for (int i = 0; i < 4; i++) {
                double a0 = i * Math.PI / 2, a1 = (i + 1) * Math.PI / 2;
                double x0 = h.x() + Math.cos(a0) * r, z0 = h.z() + Math.sin(a0) * r;
                double x1 = h.x() + Math.cos(a1) * r, z1 = h.z() + Math.sin(a1) * r;
                int lo = Batch.argb(HELP_RGB, 0.55f * pulse);
                int hi = Batch.argb(HELP_RGB, 0f);
                b.v(m, x0, h.y(), z0, lo); b.v(m, x1, h.y(), z1, lo); b.v(m, x1, h.y() + hgt, z1, hi);
                b.v(m, x0, h.y(), z0, lo); b.v(m, x1, h.y() + hgt, z1, hi); b.v(m, x0, h.y() + hgt, z0, hi);
            }
        }
        b.flush();
        Batch.end();
    }

    private static final int R = 8;       // радиус ромба (px GUI)
    private static final int EDGE = 26;   // отступ меток-«стрелок» от края экрана

    private static int clampX(TextRenderer tr, String text, int x, int w) {
        int half = tr.getWidth(text) / 2 + 5;
        return Math.max(half, Math.min(w - half, x));
    }

    /** Текст на тёмной плашке: читается на любом фоне (снег, песок, свет). */
    private static void plate(DrawContext ctx, TextRenderer tr, String text, int cx, int y, int color, boolean bold) {
        if (text == null || text.isEmpty()) return;
        int tw = tr.getWidth(text);
        ctx.fill(cx - tw / 2 - 3, y - 2, cx + tw / 2 + 4, y + 10, 0xB0000000);
        if (bold) ctx.fill(cx - tw / 2 - 3, y + 9, cx + tw / 2 + 4, y + 10, color);   // цветная подчёркивающая линия
        ctx.drawCenteredTextWithShadow(tr, Text.literal(text), cx, y, color);
    }

    private static void arrow(DrawContext ctx, int cx, int cy, float angle, int rgb) {
        MatrixStack ms = ctx.getMatrices();
        ms.push();
        ms.translate(cx, cy, 0f);
        ms.multiply(RotationAxis.POSITIVE_Z.rotation(angle));
        for (int i = 0; i < 9; i++) {                             // треугольник, остриём вдоль +x, смещён за ромб
            int half = (8 - i) / 2;
            ctx.fill(R + 3 + i, -half - 1, R + 4 + i, half + 2, 0xFF000000);
            ctx.fill(R + 4 + i, -half, R + 5 + i, half + 1, rgb);
        }
        ms.pop();
    }

    private static void diamond(DrawContext ctx, int cx, int cy, int rgb, int r) {
        for (int dy = -r - 1; dy <= r + 1; dy++) {                // тёмная обводка
            int half = r + 1 - Math.abs(dy);
            ctx.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, 0xFF000000);
        }
        for (int dy = -r; dy <= r; dy++) {                        // заливка цветом владельца
            int half = r - Math.abs(dy);
            ctx.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, rgb);
        }
        ctx.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF);     // белая точка в центре
    }

    /** Источник меток для мини-карты (MinimapModule обходит ModuleManager.MODULES и берёт всё, что реализует WaypointSource). */
    @Override
    public List<WaypointSource.Waypoint> waypoints() {
        if (!isEnabled() || !onMinimap.value) return List.of();
        MinecraftClient mc = MinecraftClient.getInstance();
        List<WaypointSource.Waypoint> out = new ArrayList<>();
        for (FriendLink.Mark m : FriendLink.marksHere(mc)) {
            String who = m.mine() ? "Я" : m.ownerName();
            String name = m.label().isEmpty() ? who : who + ": " + m.label();
            out.add(new WaypointSource.Waypoint(m.x(), m.y(), m.z(), name, FriendLink.colorFor(m.ownerName()), false));
        }
        if (showHelp.value) {
            for (FriendLink.Help h : FriendLink.helpsHere(mc)) {
                out.add(new WaypointSource.Waypoint(h.x(), h.y(), h.z(), "Помощь: " + h.ownerName() + "  " + hpText(hpOf(mc, h)), HELP_RGB, false));
            }
        }
        return out;
    }
}
