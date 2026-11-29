package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.EmotesModule;
import com.kitkatvisuals.module.ModuleManager;
import com.kitkatvisuals.render.EmoteAccess;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Emotes: на каждый кадр узнаёт, играет ли у этого игрока эмоция, и кладёт её позу в состояние рендера. */
@Mixin(PlayerEntityRenderer.class)
public abstract class PlayerEmoteMixin {
    @Inject(method = "updateRenderState(Lnet/minecraft/client/network/AbstractClientPlayerEntity;Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void kitkat$emotePose(AbstractClientPlayerEntity player, PlayerEntityRenderState state, float tickDelta, CallbackInfo ci) {
        try {
            EmotesModule m = ModuleManager.emotes;
            ((EmoteAccess) state).kitkat$setEmote(m == null ? null : m.poseFor(player));
        } catch (Throwable t) {
            try {
                ((EmoteAccess) state).kitkat$setEmote(null);
            } catch (Throwable ignored) {
                // обычная поза
            }
        }
    }
}
