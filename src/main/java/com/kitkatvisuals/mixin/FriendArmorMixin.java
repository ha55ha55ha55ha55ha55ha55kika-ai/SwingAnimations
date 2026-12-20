package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.FriendHighlightModule;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.ArmorFeatureRenderer;
import net.minecraft.client.render.entity.state.BipedEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Подсветка друзей, режим «Кожаная броня»: на время отрисовки брони друга предметы брони в render state
 * подменяются крашеной кожаной бронёй; в конце метода оригиналы возвращаются.
 */
@Mixin(ArmorFeatureRenderer.class)
public abstract class FriendArmorMixin {
    @Inject(method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/client/render/entity/state/BipedEntityRenderState;FF)V",
            at = @At("HEAD"), require = 0)
    private void kitkat$friendArmorBegin(MatrixStack m, VertexConsumerProvider p, int light, BipedEntityRenderState state,
                                         float a, float b, CallbackInfo ci) {
        FriendHighlightModule.armorBegin(state);
    }

    @Inject(method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/client/render/entity/state/BipedEntityRenderState;FF)V",
            at = @At("RETURN"), require = 0)
    private void kitkat$friendArmorEnd(MatrixStack m, VertexConsumerProvider p, int light, BipedEntityRenderState state,
                                       float a, float b, CallbackInfo ci) {
        FriendHighlightModule.armorEnd(state);
    }
}
