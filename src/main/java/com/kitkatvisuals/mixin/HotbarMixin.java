package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.HotbarModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Заменяет ванильный хотбар на свой, когда включён модуль CustomHotbar. */
@Mixin(InGameHud.class)
public abstract class HotbarMixin {
    @Inject(method = "renderHotbar(Lnet/minecraft/client/gui/DrawContext;Lnet/minecraft/client/render/RenderTickCounter;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void kitkat$hotbar(DrawContext ctx, RenderTickCounter counter, CallbackInfo ci) {
        HotbarModule m = ModuleManager.hotbar;
        if (m != null && m.isEnabled()) {
            m.draw(ctx);
            ci.cancel();
        }
    }
}
