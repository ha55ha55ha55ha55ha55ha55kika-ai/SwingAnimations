package com.kitkatvisuals.module;

import com.kitkatvisuals.cosmetics.CosmeticMesh;
import com.kitkatvisuals.cosmetics.CosmeticModel;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import com.kitkatvisuals.KitKatVisualsClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.text.Text;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Килл-эффект «Шахед»: дрон (shahed.bbmodel, анимация kill_effect) подлетает со стороны убийцы,
 * врезается в убитого и взрывается. Тело разлетается по своим ModelPart (см. RagdollFx).
 */
final class ShahedFx {
    private static final float K = 1f / 16f;          // пиксели модели -> блоки
    private static final float DRONE_END_S = 4.5f;    // анимация 4.2 с, последние 0.3 с дрон уменьшается
    private static final int MAX = 6;
    private static final int FULL_LIGHT = 0xF000F0;

    /** Дрон: точка удара, поворот к убийце, время старта. */
    private record Drone(double x, double impactY, double z, float dirX, float dirZ, long t0) { }

    private final List<Drone> drones = new ArrayList<>();
    private final List<RagdollFx> bodies = new ArrayList<>();
    private static CosmeticModel model;

    boolean active() { return !drones.isEmpty() || !bodies.isEmpty(); }

    void clear() {
        drones.clear();
        bodies.clear();
    }

    private static boolean reported;

    /** Новый удар: дрон и разбор тела. Возвращает true, если тело разобрано на части (тогда ваниль можно скрыть). */
    boolean spawn(LivingEntity le, MinecraftClient mc, long now) {
        double x = le.getX(), z = le.getZ();
        double impactY = le.getY() + le.getHeight() * 0.55;
        double dx = mc.player.getX() - x, dz = mc.player.getZ() - z;
        double l = Math.sqrt(dx * dx + dz * dz);
        if (l < 1e-3) { dx = 0; dz = 1; l = 1; }
        if (drones.size() >= MAX) drones.remove(0);
        drones.add(new Drone(x, impactY, z, (float) (dx / l), (float) (dz / l), now));

        RagdollFx body = null;
        String why = "";
        try {
            body = RagdollFx.capture(le, mc, now, x, impactY, z);
            if (body == null) why = RagdollFx.lastReason;
        } catch (Throwable t) {
            why = t.toString();
            KitKatVisualsClient.LOGGER.warn("Шахед: не удалось разобрать модель на части", t);
        }
        if (!reported && mc.inGameHud != null) {   // один раз за сессию: видно, сработал ли разбор
            reported = true;
            String msg = body != null ? "Шахед: тело разобрано на " + body.pieceCount() + " частей"
                    : "Шахед: тело не разобрано (" + why + ")";
            mc.inGameHud.getChatHud().addMessage(Text.literal(msg));
        }
        if (body == null) return false;
        if (bodies.size() >= MAX) bodies.remove(0);
        bodies.add(body);
        return true;
    }

    private static CosmeticModel drone() {
        if (model == null) model = CosmeticModel.load("shahed");
        return model;
    }

    /** Вызывать раз в тик клиента: физика частей тела. */
    void tick(MinecraftClient mc) {
        long now = System.currentTimeMillis();
        for (RagdollFx b : bodies) b.tick(mc, now);
        bodies.removeIf(b -> b.done(now));
        drones.removeIf(d -> (now - d.t0()) / 1000f > DRONE_END_S + 0.2f);
    }

    void render(RenderContext c) {
        if (!active()) return;
        long now = c.now;
        VertexConsumerProvider.Immediate vcp = c.mc.getBufferBuilders().getEntityVertexConsumers();
        CosmeticModel dm = drone();
        if (dm != null) {
            for (Drone d : drones) drawDrone(c, vcp, dm, d, (now - d.t0()) / 1000f);
        }
        for (RagdollFx b : bodies) b.render(c, vcp);
    }

    /** Дрон: пивот удара (8,16,12) в модели ставим в точку удара, ось +Z модели смотрит на убийцу. */
    private static void drawDrone(RenderContext c, VertexConsumerProvider.Immediate vcp, CosmeticModel dm, Drone d, float t) {
        if (t < 0f || t > DRONE_END_S) return;
        float s = t > DRONE_END_S - 0.3f ? (DRONE_END_S - t) / 0.3f : 1f;
        if (s <= 0.01f) return;
        float theta = (float) Math.atan2(d.dirX(), d.dirZ());
        Matrix4f m = new Matrix4f(c.m)
                .translate((float) d.x(), (float) d.impactY(), (float) d.z())
                .rotateY(theta)
                .scale(K * s)
                .translate(-8f, -16f, -12f);
        float[] q = dm.pose(t);
        CosmeticMesh.emit(vcp.getBuffer(RenderLayer.getEntityCutoutNoCull(dm.texture)), m, q,
                0f, 0f, 0f, 1f, 0f, 0f, 0f, FULL_LIGHT, false, false);
        vcp.draw();
    }
}
