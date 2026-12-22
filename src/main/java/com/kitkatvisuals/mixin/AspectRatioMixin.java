package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.AspectRatioModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.render.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AspectRatio: горизонтальный масштаб матрицы проекции мира. */
@Mixin(GameRenderer.class)
public abstract class AspectRatioMixin {
    @Inject(method = "getBasicProjectionMatrix", at = @At("RETURN"), require = 0)
    private void kitkat$stretch(float fov, CallbackInfoReturnable<Matrix4f> cir) {
        AspectRatioModule m = ModuleManager.aspectRatio;
        if (m != null && m.isEnabled() && cir.getReturnValue() != null) {
            cir.getReturnValue().m00(cir.getReturnValue().m00() / m.stretch.value);
        }
    }
}
