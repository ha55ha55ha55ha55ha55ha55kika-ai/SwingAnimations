package com.kitkatvisuals.gui;

import com.kitkatvisuals.action.ActionStore;
import com.kitkatvisuals.action.QuickAction;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.util.List;

/** Список быстрых действий: ЛКМ по строке правит, крестик удаляет, снизу добавление команды или лива. */
public final class ActionsScreen extends Screen {
    private static final int VIS = 6;
    private static final int ROW = 24;
    private static final int BTN_H = 18;
    private static final int GAP = 4;

    private final Screen parent;
    private int px, py, pw, ph, listY, btnY, btnW;
    private int scroll;

    public ActionsScreen(Screen parent) {
        super(Text.literal("Quick Actions"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        pw = Math.min(320, width - 16);
        ph = 24 + VIS * ROW + 8 + BTN_H + 12;
        px = (width - pw) / 2;
        py = Math.max(6, (height - ph) / 2);
        listY = py + 24;
        btnY = listY + VIS * ROW + 8;
        btnW = (pw - 24 - 2 * GAP) / 3;
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }

    private int maxScroll() {
        return Math.max(0, ActionStore.all().size() - VIS);
    }

    static String keyName(int key) {
        if (key < 0) return "—";
        try {
            return InputUtil.Type.KEYSYM.createFromCode(key).getLocalizedText().getString();
        } catch (Throwable t) {
            return "?";
        }
    }

    // ---------------- отрисовка ----------------

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        renderBackground(ctx, mx, my, delta);
        List<QuickAction> list = ActionStore.all();
        scroll = MathHelper.clamp(scroll, 0, maxScroll());

        Ui.rect(ctx, px, py, pw, ph, 8, Ui.BG);
        Ui.outline(ctx, px, py, pw, ph, 8, Ui.OUTLINE);
        Hud.text(ctx, "Быстрые действия", px + 12, py + 8, Ui.TEXT);
        Hud.textRight(ctx, list.size() + "/" + ActionStore.MAX, px + pw - 12, py + 8, Ui.ACCENT);

        if (list.isEmpty()) {
            String hint = "Пока пусто. Добавьте команду или лив ниже";
            Hud.text(ctx, hint, px + (pw - Hud.w(hint)) / 2, listY + VIS * ROW / 2 - 4, Ui.TEXT_DIM);
        }
        int lx = px + 12;
        int lw = pw - 24;
        for (int r = 0; r < VIS; r++) {
            int i = scroll + r;
            if (i >= list.size()) break;
            QuickAction a = list.get(i);
            int y = listY + r * ROW;
            boolean hov = mx >= lx && mx < lx + lw && my >= y && my < y + ROW - 2;
            Ui.rect(ctx, lx, y, lw, ROW - 2, 4, hov ? Ui.FIELD_HOVER : Ui.FIELD);
            Ui.rect(ctx, lx + 3, y + 2, 18, 18, 4, 0xFF000000 | a.color);
            ctx.drawItem(a.iconStack(), lx + 4, y + 3);
            String title = Ui.tr().trimToWidth(a.displayName(), lw - 24 - 60 - 18);
            Hud.text(ctx, title, lx + 26, y + 3, Ui.TEXT);
            String sub = a.type == QuickAction.Type.DISCONNECT
                    ? "Лив с сервера" + (a.confirm ? " (с подтверждением)" : "")
                    : "/" + (a.command.startsWith("/") ? a.command.substring(1) : a.command);
            Hud.text(ctx, Ui.tr().trimToWidth(sub, lw - 24 - 60 - 18), lx + 26, y + 13, Ui.TEXT_DIM);
            Hud.textRight(ctx, "[" + keyName(a.key) + "]", lx + lw - 20, y + 8, a.key < 0 ? Ui.TEXT_DIM : Ui.ACCENT);
            boolean xh = mx >= lx + lw - 16 && mx < lx + lw - 2 && my >= y && my < y + ROW - 2;
            Hud.text(ctx, "x", lx + lw - 12, y + 8, xh ? 0xFFFF6B6B : Ui.TEXT_DIM);
        }
        if (list.size() > VIS) {
            int trackH = VIS * ROW - 2;
            int thumbH = Math.max(12, trackH * VIS / list.size());
            int ty = listY + (trackH - thumbH) * scroll / Math.max(1, maxScroll());
            ctx.fill(px + pw - 8, ty, px + pw - 6, ty + thumbH, Ui.ACCENT_LINE);
        }

        button(ctx, mx, my, px + 12, "+ Команда");
        button(ctx, mx, my, px + 12 + btnW + GAP, "+ Лив");
        button(ctx, mx, my, px + 12 + 2 * (btnW + GAP), "Готово");
    }

    private void button(DrawContext ctx, int mx, int my, int x, String label) {
        boolean hov = mx >= x && mx < x + btnW && my >= btnY && my < btnY + BTN_H;
        Ui.rect(ctx, x, btnY, btnW, BTN_H, 6, hov ? Ui.FIELD_HOVER : Ui.FIELD);
        Ui.outline(ctx, x, btnY, btnW, BTN_H, 6, hov ? Ui.ACCENT_LINE : Ui.OUTLINE);
        String t = Ui.tr().trimToWidth(label, btnW - 6);
        Hud.text(ctx, t, x + (btnW - Hud.w(t)) / 2, btnY + (BTN_H - 8) / 2, Ui.TEXT);
    }

    // ---------------- ввод ----------------

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && my >= btnY && my < btnY + BTN_H) {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mx >= px + 12 && mx < px + 12 + btnW) {
                if (ActionStore.canAdd()) mc.setScreen(new ActionEditScreen(this, null, QuickAction.Type.COMMAND));
                return true;
            }
            if (mx >= px + 12 + btnW + GAP && mx < px + 12 + 2 * btnW + GAP) {
                if (ActionStore.canAdd()) mc.setScreen(new ActionEditScreen(this, null, QuickAction.Type.DISCONNECT));
                return true;
            }
            if (mx >= px + 12 + 2 * (btnW + GAP) && mx < px + 12 + 3 * btnW + 2 * GAP) {
                close();
                return true;
            }
        }
        int lx = px + 12;
        int lw = pw - 24;
        if (button == 0 && mx >= lx && mx < lx + lw && my >= listY && my < listY + VIS * ROW) {
            int i = scroll + (int) ((my - listY) / ROW);
            List<QuickAction> list = ActionStore.all();
            if (i >= 0 && i < list.size()) {
                if (mx >= lx + lw - 16) {
                    ActionStore.remove(list.get(i));
                    ActionStore.save();
                } else {
                    MinecraftClient.getInstance().setScreen(new ActionEditScreen(this, list.get(i), list.get(i).type));
                }
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (my >= listY && my < listY + VIS * ROW) {
            scroll = MathHelper.clamp(scroll - (int) Math.signum(vertical), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }
}
