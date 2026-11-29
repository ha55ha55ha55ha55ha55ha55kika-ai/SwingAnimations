package com.kitkatvisuals.emote;

/**
 * Поза тела на один кадр. Кости по порядку: root, head, body, right_arm, left_arm, right_leg, left_leg;
 * для каждой три числа (x, y, z). Значения в системе Blockbench: вращение в градусах, смещение в пикселях.
 */
public final class EmotePose {
    public final float[] rot = new float[21];
    public final float[] pos = new float[21];
}
