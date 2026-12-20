package com.kitkatvisuals.mixin;

import com.kitkatvisuals.render.FriendStateAccess;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Целевой класс: LivingEntityRenderState. Хранит флаг «друг» для подсветки друзей. */
@Mixin(LivingEntityRenderState.class)
public class FriendStateMixin implements FriendStateAccess {
    @Unique
    private boolean kitkat$friend;

    @Override
    public boolean kitkat$isFriend() { return kitkat$friend; }

    @Override
    public void kitkat$setFriend(boolean v) { kitkat$friend = v; }
}
