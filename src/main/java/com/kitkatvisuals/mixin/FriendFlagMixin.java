package com.kitkatvisuals.mixin;

import com.kitkatvisuals.module.FriendHighlightModule;
import com.kitkatvisuals.render.FriendStateAccess;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Подсветка друзей: в конце updateRenderState решаем, друг ли это (и в радиусе ли), и пишем флаг в render state. */
@Mixin(LivingEntityRenderer.class)
public abstract class FriendFlagMixin<T extends LivingEntity, S extends LivingEntityRenderState, M extends EntityModel<? super S>> {
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void kitkat$friendFlag(T entity, S state, float tickDelta, CallbackInfo ci) {
        if (state instanceof FriendStateAccess f) f.kitkat$setFriend(FriendHighlightModule.isTarget(entity));
    }
}
