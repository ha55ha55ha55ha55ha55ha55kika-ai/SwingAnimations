package com.kitkatvisuals.mixin;

import com.kitkatvisuals.emote.EmotePose;
import com.kitkatvisuals.render.EmoteAccess;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Хранит позу эмоции в состоянии рендера игрока. */
@Mixin(PlayerEntityRenderState.class)
public class EmoteStateMixin implements EmoteAccess {
    @Unique
    private EmotePose kitkat$emote;

    @Override
    public EmotePose kitkat$getEmote() {
        return kitkat$emote;
    }

    @Override
    public void kitkat$setEmote(EmotePose p) {
        kitkat$emote = p;
    }
}
