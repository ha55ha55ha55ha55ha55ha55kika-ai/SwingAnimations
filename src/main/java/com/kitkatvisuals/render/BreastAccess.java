package com.kitkatvisuals.render;

import com.kitkatvisuals.breasts.BreastRenderData;

/** Доступ к данным груди в состоянии рендера игрока (реализуется миксином BreastStateMixin). */
public interface BreastAccess {
    BreastRenderData kitkat$getBreasts();

    void kitkat$setBreasts(BreastRenderData d);
}
