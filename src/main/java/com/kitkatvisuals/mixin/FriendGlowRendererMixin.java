package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.FriendHighlightModule;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Подсветка друзей, режим «Свечение», часть 1: открывает и закрывает «окно» отрисовки сущности.
 * Запоминает модель тела и провайдер буферов; сами слои свечения рисует FriendGlowModelMixin.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class FriendGlowRendererMixin {
    @Inject(method = "render(Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("HEAD"), require = 0)
    private void kitkat$friendGlowBegin(LivingEntityRenderState state, MatrixStack m, VertexConsumerProvider p, int light, CallbackInfo ci) {
        Object body = ((LivingEntityRenderer<?, ?, ?>) (Object) this).getModel();
        FriendHighlightModule.glowBegin(state, body, p);
    }

    @Inject(method = "render(Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("RETURN"), require = 0)
    private void kitkat$friendGlowEnd(CallbackInfo ci) {
        FriendHighlightModule.glowEnd();
    }
}
