package com.kitkatvisuals.mixin;

import com.kitkatvisuals.emote.EmoteApply;
import com.kitkatvisuals.emote.EmotePose;
import com.kitkatvisuals.render.EmoteAccess;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Emotes: после обычной расстановки частей тела накладывает позу эмоции (рукава, штаны и куртка повторяют основные части). */
@Mixin(PlayerEntityModel.class)
public abstract class PlayerModelEmoteMixin {
    @Inject(method = "setAngles(Lnet/minecraft/client/render/entity/state/PlayerEntityRenderState;)V", at = @At("TAIL"), require = 0)
    private void kitkat$applyEmote(PlayerEntityRenderState state, CallbackInfo ci) {
        try {
            EmotePose p = ((EmoteAccess) state).kitkat$getEmote();
            if (p != null) EmoteApply.apply((PlayerEntityModel) (Object) this, p);
        } catch (Throwable ignored) {
            // при сбое остаётся обычная поза
        }
    }
}
