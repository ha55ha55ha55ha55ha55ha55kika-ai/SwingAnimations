package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.FriendHighlightModule;
import net.minecraft.client.model.Model;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Подсветка друзей, режим «Свечение», часть 2. Целевой класс: Model, метод render(MatrixStack, VertexConsumer, int, int, int).
 * После отрисовки модели тела друга матрица стоит в позе модели, поэтому слои свечения рисуются прямо здесь.
 */
@Mixin(Model.class)
public abstract class FriendGlowModelMixin {
    @Inject(method = "render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V",
            at = @At("RETURN"), require = 0)
    private void kitkat$friendGlowDraw(MatrixStack m, VertexConsumer vc, int light, int overlay, int color, CallbackInfo ci) {
        FriendHighlightModule.glowAfterBody((Model) (Object) this, m);
    }
}
