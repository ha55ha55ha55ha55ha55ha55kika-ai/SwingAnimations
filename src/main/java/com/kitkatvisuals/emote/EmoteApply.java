package com.kitkatvisuals.emote;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Накладывает позу из Blockbench на части модели игрока.
 *
 * Системы координат: в Blockbench Y вверх, лицо смотрит в +Z, правая рука в -X. В модели игрока Minecraft Y вниз, лицо в -Z
 * (это поворот на 180° вокруг X): тангаж (X) переносится как есть, рыскание (Y) и крен (Z) меняют знак, смещение (x, y, z)
 * становится (x, -y, -z). Кость root двигает и вращает всё тело вокруг стоп.
 * Вращение кости в Blockbench идёт вокруг её собственной точки (у тела это бёдра, у руки центр плеча), а у частей
 * Minecraft своя точка вращения, поэтому новая точка считается так, чтобы картинка совпала с Blockbench.
 */
public final class EmoteApply {
    private EmoteApply() {}

    private static final float DEG = (float) Math.PI / 180f;
    /** Точки вращения костей Blockbench в системе Minecraft: head, body, right_arm, left_arm, right_leg, left_leg. */
    private static final float[][] BB = {{0, 0, 0}, {0, 12, 0}, {-6, 2, 0}, {6, 2, 0}, {-2, 12, 0}, {2, 12, 0}};
    /** Точки вращения этих частей в обычной модели игрока. */
    private static final float[][] REST = {{0, 0, 0}, {0, 0, 0}, {-5, 2, 0}, {5, 2, 0}, {-1.9f, 12, 0.1f}, {1.9f, 12, 0.1f}};

    public static void apply(PlayerEntityModel model, EmotePose ps) {
        ModelPart[] parts = {model.head, model.body, model.rightArm, model.leftArm, model.rightLeg, model.leftLeg};
        float[] r = ps.rot;
        float[] p = ps.pos;
        Quaternionf qRoot = new Quaternionf().rotationZYX(-r[2] * DEG, -r[1] * DEG, r[0] * DEG);
        Vector3f tRoot = new Vector3f(p[0], -p[1], -p[2]);
        Vector3f rp = new Vector3f(0f, 24f, 0f);                      // стопы: центр вращения root
        Vector3f euler = new Vector3f();
        for (int i = 0; i < 6; i++) {
            int b = (i + 1) * 3;
            Quaternionf qPart = new Quaternionf().rotationZYX(-r[b + 2] * DEG, -r[b + 1] * DEG, r[b] * DEG);
            Vector3f tPart = new Vector3f(p[b], -p[b + 1], -p[b + 2]);
            Vector3f pb = new Vector3f(BB[i][0], BB[i][1], BB[i][2]);
            Vector3f pj = new Vector3f(REST[i][0], REST[i][1], REST[i][2]);
            // новая точка = RP + tRoot + Rroot * (Pb + tPart - RP + Rpart * (Pj - Pb))
            Vector3f v = new Vector3f(pj).sub(pb);
            qPart.transform(v);
            v.add(pb).add(tPart).sub(rp);
            qRoot.transform(v);
            v.add(rp).add(tRoot);
            new Quaternionf(qRoot).mul(qPart).getEulerAnglesZYX(euler);
            ModelPart mp = parts[i];
            mp.pivotX = v.x;
            mp.pivotY = v.y;
            mp.pivotZ = v.z;
            mp.pitch = euler.x;
            mp.yaw = euler.y;
            mp.roll = euler.z;
        }
        model.hat.copyTransform(model.head);
        model.jacket.copyTransform(model.body);
        model.leftSleeve.copyTransform(model.leftArm);
        model.rightSleeve.copyTransform(model.rightArm);
        model.leftPants.copyTransform(model.leftLeg);
        model.rightPants.copyTransform(model.rightLeg);
    }
}
