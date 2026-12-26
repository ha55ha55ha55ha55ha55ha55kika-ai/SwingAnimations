package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.CustomWorldModule;
import com.kitkatvisuals.module.ModuleManager;
import com.kitkatvisuals.module.RemovalsModule;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * CustomWorld: подмена погоды только для клиентского мира (время суток: ClientWorldTimeMixin).
 * ServerWorld (встроенный сервер) не затрагивается. require = 0: при другой сигнатуре просто ничего не меняется.
 */
@Mixin(World.class)
public abstract class WorldMixin {
    @Inject(method = "getRainGradient", at = @At("RETURN"), cancellable = true, require = 0)
    private void swa$rain(float delta, CallbackInfoReturnable<Float> cir) {
        try {
            CustomWorldModule m = ModuleManager.customWorld;
            RemovalsModule r = ModuleManager.removals;
            boolean off = (m != null && m.clearWeatherOn()) || (r != null && r.rainOff());
            if (off && (Object) this instanceof ClientWorld) cir.setReturnValue(0f);
        } catch (Throwable ignored) {
            // косметика
        }
    }

    @Inject(method = "getThunderGradient", at = @At("RETURN"), cancellable = true, require = 0)
    private void swa$thunder(float delta, CallbackInfoReturnable<Float> cir) {
        try {
            CustomWorldModule m = ModuleManager.customWorld;
            RemovalsModule r = ModuleManager.removals;
            boolean off = (m != null && m.clearWeatherOn()) || (r != null && r.rainOff());
            if (off && (Object) this instanceof ClientWorld) cir.setReturnValue(0f);
        } catch (Throwable ignored) {
            // косметика
        }
    }
}
