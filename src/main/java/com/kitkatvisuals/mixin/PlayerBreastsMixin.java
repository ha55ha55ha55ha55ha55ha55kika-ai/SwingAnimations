package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.BreastsModule;
import com.kitkatvisuals.module.ModuleManager;
import com.kitkatvisuals.render.BreastAccess;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Breasts: на каждом кадре считает физику (один тик на игровой тик) и кладёт снимок в состояние рендера.
 * require = 0 и try/catch: при несовпадении сигнатуры игра не падает.
 */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerBreastsMixin {
    @Inject(method = "updateRenderState(Lnet/minecraft/client/network/AbstractClientPlayerEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void kitkat$breasts(AbstractClientPlayerEntity player, PlayerEntityRenderState state, float tickDelta, CallbackInfo ci) {
        try {
            BreastsModule m = ModuleManager.breasts;
            ((BreastAccess) state).kitkat$setBreasts(m == null ? null : m.snapshot(player, state, tickDelta));
        } catch (Throwable ignored) {
            // косметика: при сбое грудь просто не рисуется
            ((BreastAccess) state).kitkat$setBreasts(null);
        }
    }
}
