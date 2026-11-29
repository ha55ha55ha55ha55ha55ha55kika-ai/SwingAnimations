package com.kitkatvisuals.gui;

import com.kitkatvisuals.emote.EmoteClip;
import com.kitkatvisuals.module.EmotesModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Меню выбора эмоции: кнопки по три в ряд и «Остановить». */
public final class EmotesScreen extends Screen {
    private static final int COLS = 3;
    private static final int W = 112;
    private static final int H = 20;
    private static final int GAP = 6;
    private int top;

    public EmotesScreen() {
        super(Text.translatable("kitkatvisuals.emotes.title"));
    }

    @Override
    protected void init() {
        String[] ids = EmoteClip.IDS;
        int rows = (ids.length + COLS - 1) / COLS;
        int totalW = COLS * W + (COLS - 1) * GAP;
        int x0 = (width - totalW) / 2;
        top = Math.max(30, (height - (rows * (H + GAP) + H + 14)) / 2);
        for (int i = 0; i < ids.length; i++) {
            String id = ids[i];
            int x = x0 + (i % COLS) * (W + GAP);
            int y = top + (i / COLS) * (H + GAP);
            addDrawableChild(ButtonWidget.builder(Text.translatable("kitkatvisuals.emote." + id), b -> {
                EmotesModule m = ModuleManager.emotes;
                if (m != null) m.play(id);
                close();
            }).dimensions(x, y, W, H).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.translatable("kitkatvisuals.emotes.stop"), b -> {
            EmotesModule m = ModuleManager.emotes;
            if (m != null) m.stop();
            close();
        }).dimensions(x0, top + rows * (H + GAP) + 6, totalW, H).build());
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, top - 16, 0xFFFFFF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
