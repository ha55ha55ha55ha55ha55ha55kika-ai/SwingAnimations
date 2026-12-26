package com.kitkatvisuals.mixin;

import com.kitkatvisuals.util.TpsMeter;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** TPS: отмечает приход пакета времени мира. TAIL выполняется один раз, уже в клиентском потоке. */
@Mixin(ClientPlayNetworkHandler.class)
public abstract class TpsMixin {
    @Inject(method = "onWorldTimeUpdate", at = @At("TAIL"), require = 0)
    private void kitkat$time(CallbackInfo ci) {
        TpsMeter.packet(System.currentTimeMillis());
    }

    @Inject(method = "onGameJoin", at = @At("TAIL"), require = 0)
    private void kitkat$join(CallbackInfo ci) {
        TpsMeter.reset();
    }
}
