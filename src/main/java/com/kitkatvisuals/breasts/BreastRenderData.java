package com.kitkatvisuals.breasts;

/** Снимок параметров груди на один кадр: считается в updateRenderState, читается слоем рендера. */
public final class BreastRenderData {
    public float size;          // сглаженный размер (с интерполяцией)
    public float posX, posY, rot;
    public float cleavage;      // 0..0.3 (до 30 градусов)
    public float offX, offY, offZ;
    public boolean physics;
    public boolean breathing;
    public boolean jacket;      // рисовать слой «куртки» (второй слой скина)
    public boolean armored;     // надет нагрудник: грудь сдвигается вперёд на 0.01 (только если разрешено показывать)
    public float ageInTicks;
    public float scale = 1f, width = 1f, height = 1f, depth = 1f; // масштаб формы
    public float tilt;          // доп. угол наклона, градусы
    public float sag;           // 0..1: обвисание (уменьшает подъём)
    public float breathAmp = 1f;
    public boolean clip = true; // не давать груди торчать сквозь спину тела
}
