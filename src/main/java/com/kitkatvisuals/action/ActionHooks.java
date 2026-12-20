package com.kitkatvisuals.action;

import com.kitkatvisuals.gui.Ui;
import com.kitkatvisuals.mixin.HandledScreenAccessor;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Срабатывание действий по клавишам и кнопки действий над экраном инвентаря. Без миксинов, только Fabric API. */
public final class ActionHooks {
    private static final int BTN = 20;
    private static final int GAP = 2;
    private static final int PANEL_W = 176;
    private static final int PANEL_H = 166;

    private ActionHooks() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ActionHooks::tick);
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (screen instanceof InventoryScreen) {
                ScreenEvents.afterRender(screen).register(ActionHooks::renderButtons);
                ScreenMouseEvents.allowMouseClick(screen).register(ActionHooks::clickButtons);
            }
        });
    }

    // ---------------- клавиши ----------------

    private static void tick(MinecraftClient mc) {
        ActionRunner.tick(mc);
        // Срабатывает только в открытом мире и без экранов (чат, ввод, меню и т.п.)
        boolean canFire = mc.world != null && mc.player != null && mc.currentScreen == null && mc.getOverlay() == null;
        long window = mc.getWindow().getHandle();
        List<QuickAction> list = new ArrayList<>(ActionStore.all());
        for (QuickAction a : list) {
            if (a.key < 0) {
                a.keyDown = false;
                continue;
            }
            boolean down = InputUtil.isKeyPressed(window, a.key);
            if (down && !a.keyDown && canFire) ActionRunner.run(mc, a);
            a.keyDown = down; // клавиша, зажатая до закрытия экрана, не срабатывает задним числом
        }
    }

    // ---------------- кнопки в инвентаре ----------------

    private static List<QuickAction> shown() {
        List<QuickAction> out = new ArrayList<>();
        for (QuickAction a : ActionStore.all()) if (a.inventory) out.add(a);
        return out;
    }

    /** Левый верхний угол кнопки i; ряды над панелью инвентаря, а если сверху нет места, под панелью. */
    private static int[] pos(Screen screen, int i, int count) {
        HandledScreenAccessor acc = (HandledScreenAccessor) screen;
        int gx = acc.kitkat$getX();
        int gy = acc.kitkat$getY();
        int perRow = Math.max(1, PANEL_W / (BTN + GAP));
        int rows = (count + perRow - 1) / perRow;
        int blockH = rows * (BTN + GAP);
        int y0 = gy - blockH - 2 >= 0 ? gy - blockH - 2 : gy + PANEL_H + 2;
        return new int[]{gx + (i % perRow) * (BTN + GAP), y0 + (i / perRow) * (BTN + GAP)};
    }

    private static void renderButtons(Screen screen, DrawContext ctx, int mx, int my, float delta) {
        try {
            List<QuickAction> list = shown();
            QuickAction hovered = null;
            for (int i = 0; i < list.size(); i++) {
                QuickAction a = list.get(i);
                int[] p = pos(screen, i, list.size());
                boolean hov = mx >= p[0] && mx < p[0] + BTN && my >= p[1] && my < p[1] + BTN;
                if (hov) hovered = a;
                Ui.rect(ctx, p[0], p[1], BTN, BTN, 4, 0xFF000000 | a.color);
                Ui.outline(ctx, p[0], p[1], BTN, BTN, 4, hov ? 0xFFFFFFFF : 0x66000000);
                ctx.drawItem(a.iconStack(), p[0] + 2, p[1] + 2);
            }
            if (hovered != null) {
                ctx.drawTooltip(MinecraftClient.getInstance().textRenderer, Text.literal(hovered.displayName()), mx, my);
            }
        } catch (Throwable ignored) {
            // кнопки не должны ломать инвентарь
        }
    }

    /** @return false: клик поглощён кнопкой и до слотов инвентаря не доходит. */
    private static boolean clickButtons(Screen screen, double mx, double my, int button) {
        try {
            if (button != 0) return true;
            List<QuickAction> list = shown();
            for (int i = 0; i < list.size(); i++) {
                int[] p = pos(screen, i, list.size());
                if (mx >= p[0] && mx < p[0] + BTN && my >= p[1] && my < p[1] + BTN) {
                    ActionRunner.run(MinecraftClient.getInstance(), list.get(i));
                    return false;
                }
            }
        } catch (Throwable ignored) {
            // при сбое клик работает как в ванили
        }
        return true;
    }
}
