package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.PictureScreen;
import com.kitkatvisuals.media.Pictures;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

/** Свои картинки и гифки на экране. Расставляются на экране /pictures (или «Картинки» в телефоне). */
public final class PicturesModule extends Module {
    public PicturesModule() {
        super("pictures", "Pictures", "hud");
        this.enabled = true;
    }

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.hudHidden || mc.currentScreen instanceof PictureScreen) return;
        for (Pictures.Picture p : Pictures.placed()) {
            Pictures.draw(ctx, p, Math.round(p.x * ctx.getScaledWindowWidth()), Math.round(p.y * ctx.getScaledWindowHeight()));
        }
    }
}
