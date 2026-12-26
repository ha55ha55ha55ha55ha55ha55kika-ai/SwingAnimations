package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.CustomWorldModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * CustomWorld: подмена времени суток. Перехватываются свойства клиентского мира: из них время берут
 * и getTimeOfDay(), и getLunarTime() (небо, солнце, фазы луны). Сервер не затрагивается.
 */
@Mixin(ClientWorld.Properties.class)
public abstract class ClientWorldTimeMixin {
    @Inject(method = "getTimeOfDay", at = @At("RETURN"), cancellable = true, require = 0)
    private void swa$timeOfDay(CallbackInfoReturnable<Long> cir) {
        CustomWorldModule m = ModuleManager.customWorld;
        if (m == null) return;
        long t = m.forcedTime();
        if (t >= 0L) cir.setReturnValue(t);
    }
}
