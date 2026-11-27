package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.CosmeticsModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cosmetics / коляска: игрок в надетой коляске рисуется сидя (ванильная поза «в транспорте»: ноги вперёд, руки перед собой)
 * и без маха руками и ногами при ходьбе: колёса крутятся от пройденного пути, а не ноги. Только клиентская картинка:
 * сущность, хитбокс и сервер не меняются. require = 0 и try/catch: при несовпадении сигнатуры игра не падает.
 */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerWheelchairMixin {
    @Inject(method = "updateRenderState(Lnet/minecraft/client/network/AbstractClientPlayerEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void kitkat$wheelchairSeat(AbstractClientPlayerEntity player, PlayerEntityRenderState state, float tickDelta, CallbackInfo ci) {
        try {
            CosmeticsModule m = ModuleManager.cosmetics;
            if (m == null || !m.isInWheelchair(player)) return;
            state.hasVehicle = true;                 // сидячая поза ванильной модели
            state.limbAmplitudeMultiplier = 0f;      // руки и ноги не машут: едем на колёсах
        } catch (Throwable ignored) {
            // косметика: при сбое остаёмся в обычной позе
        }
    }
}
