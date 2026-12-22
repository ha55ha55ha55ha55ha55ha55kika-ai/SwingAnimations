package com.kitkatvisuals.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * Выбор из списка поверх меню: все варианты видны сразу (несколько колонок, без прокрутки), тап выбирает.
 * Тап мимо списка или Esc закрывает без изменений.
 */
public class DropdownScreen extends Screen {
    private static final int ITEM_H = 18;
    private static final int PAD = 6;

    private final Screen parent;
    private final List<Text> options;
    private final int current;
    private final IntConsumer pick;
    private int cols, rows, colW, bx, by, bw, bh;

    public DropdownScreen(Screen parent, Text title, List<Text> options, int current, IntConsumer pick) {
        super(title);
        this.parent = parent;
        this.options = options;
        this.current = current;
        this.pick = pick;
    }

    @Override
    protected void init() {
        int maxRows = Math.max(1, (height - 40) / ITEM_H);
        cols = Math.max(1, (options.size() + maxRows - 1) / maxRows);
        rows = (options.size() + cols - 1) / cols;
        int widest = Hud.w(title.getString());
        for (Text t : options) widest = Math.max(widest, Hud.w(t.getString()));
        colW = Math.min(Math.max(90, widest + 16), (width - 16 - PAD * 2) / cols);
        bw = colW * cols + PAD * 2;
        bh = rows * ITEM_H + PAD * 2 + 14;
        bx = (width - bw) / 2;
        by = (height - bh) / 2;
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        ctx.fill(0, 0, width, height, 0x99000000);
        Ui.rect(ctx, bx, by, bw, bh, 8, 0xF0101018);
        Ui.outline(ctx, bx, by, bw, bh, 8, Ui.OUTLINE);
        Hud.text(ctx, title.getString(), bx + PAD + 2, by + PAD, Ui.TEXT_DIM);
        for (int i = 0; i < options.size(); i++) {
            int x = bx + PAD + (i / rows) * colW;
            int y = by + PAD + 14 + (i % rows) * ITEM_H;
            boolean hover = indexAt(mx, my) == i;
            if (i == current || hover) Ui.rect(ctx, x, y, colW - 2, ITEM_H - 2, 4, i == current ? Ui.FIELD_HOVER : Ui.FIELD);
            Hud.text(ctx, Ui.tr().trimToWidth(options.get(i).getString(), colW - 10), x + 5, y + 4, i == current ? Ui.ACCENT : Ui.TEXT);
        }
    }

    private int indexAt(double mx, double my) {
        double rx = mx - bx - PAD;
        double ry = my - by - PAD - 14;
        if (rx < 0 || ry < 0 || rx >= cols * colW || ry >= rows * ITEM_H) return -1;
        int i = (int) (rx / colW) * rows + (int) (ry / ITEM_H);
        return i < options.size() ? i : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int i = indexAt(mx, my);
        if (i >= 0) {
            pick.accept(i);
            close();
        } else if (mx < bx || my < by || mx >= bx + bw || my >= by + bh) {
            close();
        }
        return true;
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
