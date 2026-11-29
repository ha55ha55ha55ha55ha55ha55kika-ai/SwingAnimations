package com.kitkatvisuals.mixin;

import com.kitkatvisuals.breasts.BreastRenderData;
import com.kitkatvisuals.render.BreastAccess;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Хранит данные груди в состоянии рендера игрока. */
@Mixin(PlayerEntityRenderState.class)
public class BreastStateMixin implements BreastAccess {
    @Unique
    private BreastRenderData kitkat$breasts;

    @Override
    public BreastRenderData kitkat$getBreasts() { return kitkat$breasts; }

    @Override
    public void kitkat$setBreasts(BreastRenderData d) { kitkat$breasts = d; }
}
