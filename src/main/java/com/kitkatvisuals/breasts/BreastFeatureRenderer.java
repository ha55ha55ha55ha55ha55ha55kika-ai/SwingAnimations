package com.kitkatvisuals.breasts;

import com.kitkatvisuals.render.BreastAccess;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import org.joml.Quaternionf;

/**
 * Слой рендера груди поверх модели игрока. Трансформации повторяют GenderLayer из Female Gender Mod
 * (LGPL-3.0, (c) WildfireRomeo), перенесённые на Yarn 1.21.4.
 */
public final class BreastFeatureRenderer extends FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> {
    private static final float DEG = (float) Math.PI / 180f;
    private final BreastBox lBreast = new BreastBox(true, false);
    private final BreastBox rBreast = new BreastBox(false, false);
    private final BreastBox lWear = new BreastBox(true, true);
    private final BreastBox rWear = new BreastBox(false, true);

    public BreastFeatureRenderer(FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel> ctx) {
        super(ctx);
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider consumers, int light,
                       PlayerEntityRenderState state, float limbAngle, float limbDistance) {
        BreastRenderData d = ((BreastAccess) state).kitkat$getBreasts();
        if (d == null || state.invisible || state.skinTextures == null) return;

        float bSize = d.size;
        float breastSize = Math.min(bSize * 1.5f, 0.7f);
        if (bSize > 0.7f) breastSize = bSize;
        if (breastSize < 0.02f) return;
        float zOffset = 0.0625f - bSize * 0.0625f;
        breastSize += 0.5f * Math.abs(bSize - 0.7f) * 2f;
        int outward = Math.min(Math.round(d.cleavage * 100f), 30);

        RenderLayer type = RenderLayer.getEntityTranslucent(state.skinTextures.texture());
        VertexConsumer vc = consumers.getBuffer(type);
        int overlay = LivingEntityRenderer.getOverlay(state, 0f);

        for (int s = 0; s < 2; s++) {
            boolean left = s == 0;
            matrices.push();
            try {
                transform(matrices, d, left, bSize, breastSize, zOffset, outward);
                (left ? lBreast : rBreast).render(matrices.peek(), vc, light, overlay, 0xFFFFFFFF);
                if (d.jacket && getContextModel().jacket.visible) {
                    matrices.translate(0f, 0f, -0.015f);
                    matrices.scale(1.05f, 1.05f, 1.05f);
                    (left ? lWear : rWear).render(matrices.peek(), vc, light, overlay, 0xFFFFFFFF);
                }
            } finally {
                matrices.pop();
            }
        }
    }

    private void transform(MatrixStack m, BreastRenderData d, boolean left, float bSize, float breastSize,
                           float zOffset, int outward) {
        PlayerEntityModel model = getContextModel();
        model.getRootPart().rotate(m);
        model.body.rotate(m);

        float sign = left ? 1f : -1f;
        float offX = Math.round(d.offX * 10f) / 10f;
        float offY = -Math.round(d.offY * 10f) / 10f;
        float offZ = -Math.round(d.offZ * 10f) / 10f;

        if (d.physics) m.translate(d.posX / 32f, d.posY / 32f, 0f);

        m.translate(sign * offX * 0.0625f, 0.05625f + offY * 0.0625f, zOffset - 0.0625f * 2f + offZ * 0.0425f);
        // uniboob: обе стороны делят одно вращение вокруг центра
        if (d.physics) m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(d.rot));

        float rotation = breastSize;
        if (d.physics) {
            m.translate(0f, -0.035f * breastSize, 0f);
            rotation -= d.posY / 12f;
        }
        rotation = Math.min(rotation, breastSize + 0.2f);
        rotation = Math.min(rotation, 1f);
        rotation *= 1f - 0.7f * d.sag;

        if (d.armored) m.translate(0f, 0f, 0.01f);

        Quaternionf q = (left ? RotationAxis.POSITIVE_Y : RotationAxis.NEGATIVE_Y).rotationDegrees(outward)
                .rotateX((-35f * rotation - d.tilt) * DEG);
        if (d.breathing) {
            float f5 = -(float) Math.cos(d.ageInTicks * 0.09F) * 0.45F + 0.45F;
            q.rotateX(f5 * d.breathAmp * DEG);
        }
        m.multiply(q);
        // масштаб формы; очень большой размер ещё и увеличивает саму грудь. Точка масштабирования: верх у центра груди
        float k = d.scale * (1f + Math.max(0f, bSize - 0.8f) * 0.75f);
        m.scale(0.9995f * k * d.width, k * d.height, k * d.depth); // 0.9995 против z-fighting
    }
}
