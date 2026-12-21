package com.kitkatvisuals.module;

import com.kitkatvisuals.mixin.ModelPartAccessor;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Тело убитого, разобранное по его собственным ModelPart: голова, торс, руки, ноги, второй слой.
 * Снимок делается в момент смерти: модель в позе смерти, текстура и мировые матрицы частей.
 * Дальше каждая часть — отдельное твёрдое тело: импульс, вращение, гравитация, опора о блоки.
 * Ничего не заменяется своими кубоидами: рисуем те же ModelPart, что рисует ванилла.
 * Единицы: блоки и блоки/тик (модели ванили приводятся к блокам через pivot/16 и ModelPart.render).
 */
final class RagdollFx {
    /** Момент удара дрона (секунды после смерти): с этого времени части получают импульс. */
    static final long IMPACT_MS = 1200L;
    /** Сколько тело остаётся на земле. */
    static final long END_MS = 6000L;
    private static final double GRAVITY = 0.08;      // блоки/тик^2
    private static final float AIR_DRAG = 0.98f;
    private static final float GROUND_EPS = 0.05f;   // зазор от поверхности блока
    private static final float GROUND_BOUNCE = 0.25f;
    private static final float GROUND_FRICTION = 0.6f;

    /** Слой, который двигается вместе с основной частью: у них общий импульс. */
    private static final Map<String, String> OVERLAY_OF = Map.ofEntries(
            Map.entry("hat", "head"), Map.entry("jacket", "body"),
            Map.entry("left_sleeve", "left_arm"), Map.entry("right_sleeve", "right_arm"),
            Map.entry("left_pants", "left_leg"), Map.entry("right_pants", "right_leg"));

    /** Одна часть модели как твёрдое тело. part: копия без детей и с нулевой позой; rest0: вращение покоя; p: точка опоры. */
    private static final class Piece {
        final ModelPart part;
        final Matrix4f rest0;
        final Vector3f p;
        final Vector3f v = new Vector3f();
        final Vector3f w = new Vector3f();
        final Quaternionf q = new Quaternionf();
        final String seed;

        Piece(ModelPart part, Matrix4f frame, String seed) {
            this.part = part;
            this.rest0 = new Matrix4f(frame).setTranslation(0f, 0f, 0f);
            this.p = frame.getTranslation(new Vector3f());
            this.seed = seed;
        }
    }

    private final List<Piece> pieces = new ArrayList<>();
    private final Identifier texture;
    private final int light;
    private final long t0;
    private final Vector3f impact;
    private final Random rnd = new Random();
    private boolean launched;
    private boolean renderFailed;

    /** Почему последний снимок не получился (для отчёта в чат). */
    static String lastReason = "";

    int pieceCount() { return pieces.size(); }

    private RagdollFx(Identifier texture, int light, long t0, double ix, double iy, double iz) {
        this.texture = texture;
        this.light = light;
        this.t0 = t0;
        this.impact = new Vector3f((float) ix, (float) iy, (float) iz);
    }

    /**
     * Снимок тела в момент смерти. Возвращает null, если у сущности нет живой модели
     * (тогда эффект для неё ограничивается дроном).
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    static RagdollFx capture(LivingEntity le, MinecraftClient mc, long now, double ix, double iy, double iz) {
        EntityRenderer r = mc.getEntityRenderDispatcher().getRenderer(le);
        if (!(r instanceof LivingEntityRenderer lr)) {
            lastReason = "рендерер " + r.getClass().getSimpleName() + " не рисует живую модель";
            return null;
        }
        LivingEntityRenderState state = (LivingEntityRenderState) r.createRenderState();
        r.updateRenderState(le, state, 0f);
        EntityModel model = lr.getModel();
        model.setAngles(state);                       // поза смерти, как её рисует ванилла
        ModelPart root = model.getRootPart();
        Identifier tex = lr.getTexture(state);
        int light = mc.getEntityRenderDispatcher().getLight(le, 0f);

        // мир <- модель: сдвиг к позиции, поворот по телу, переворот (модель ванили перевёрнута по Y), подъём до ног
        Matrix4f base = new Matrix4f()
                .translate((float) le.getX(), (float) le.getY(), (float) le.getZ())
                .rotateY((float) Math.toRadians(180.0 - le.getBodyYaw()))
                .scale(-1f, -1f, 1f)
                .translate(0f, -1.501f, 0f);
        RagdollFx out = new RagdollFx(tex, light, now, ix, iy, iz);
        out.collect(root, base, "root");
        if (out.pieces.isEmpty()) {
            lastReason = "в модели нет частей с кубоидами";
            return null;
        }
        return out;
    }

    /** Обход дерева частей: для каждой части с кубоидами — отдельное тело с матрицей её системы координат. */
    private void collect(ModelPart part, Matrix4f parent, String name) {
        Matrix4f frame = new Matrix4f(parent)
                .translate(part.pivotX / 16f, part.pivotY / 16f, part.pivotZ / 16f)
                .rotateZYX(part.roll, part.yaw, part.pitch)
                .scale(part.xScale, part.yScale, part.zScale);
        ModelPartAccessor acc = (ModelPartAccessor) (Object) part;
        List<ModelPart.Cuboid> cubes = acc.kitkat$cuboids();
        if (cubes != null && !cubes.isEmpty()) {
            String seed = OVERLAY_OF.getOrDefault(name, name);
            pieces.add(new Piece(new ModelPart(cubes, Map.of()), frame, seed));
        }
        Map<String, ModelPart> kids = acc.kitkat$children();
        if (kids == null) return;
        for (Map.Entry<String, ModelPart> e : kids.entrySet()) {
            collect(e.getValue(), frame, e.getKey());
        }
    }

    boolean done(long now) { return now - t0 > END_MS; }

    /** Части стоят в позе смерти до удара, после — физика. Вызывать раз в тик клиента. */
    void tick(MinecraftClient mc, long now) {
        if (done(now)) return;
        if (!launched) {
            if (now - t0 < IMPACT_MS) return;
            launch();
        }
        World world = mc.world;
        for (Piece pc : pieces) step(pc, world);
    }

    /** Импульс: от точки удара наружу, у частей одного слоя общий. */
    private void launch() {
        Map<String, Vector3f[]> byseed = new HashMap<>();
        for (Piece pc : pieces) {
            Vector3f[] imp = byseed.computeIfAbsent(pc.seed, k -> impulse(pc.p));
            pc.v.set(imp[0]);
            pc.w.set(imp[1]);
        }
        launched = true;
    }

    private Vector3f[] impulse(Vector3f at) {
        Vector3f d = new Vector3f(at).sub(impact);
        if (d.length() < 0.05f) d.set((float) rnd.nextGaussian(), 0f, (float) rnd.nextGaussian());
        d.y = 0f;
        if (d.lengthSquared() < 1e-6f) d.set(1f, 0f, 0f);
        d.normalize();
        d.x += (rnd.nextFloat() - 0.5f) * 0.6f;
        d.z += (rnd.nextFloat() - 0.5f) * 0.6f;
        d.normalize();
        float speed = 0.08f + rnd.nextFloat() * 0.08f;
        Vector3f v = new Vector3f(d).mul(speed);
        v.y = 0.15f + rnd.nextFloat() * 0.15f;
        Vector3f axis = new Vector3f((float) rnd.nextGaussian(), (float) rnd.nextGaussian(), (float) rnd.nextGaussian());
        if (axis.lengthSquared() < 1e-6f) axis.set(0f, 1f, 0f);
        axis.normalize().mul(0.1f + rnd.nextFloat() * 0.2f);   // рад/тик
        return new Vector3f[]{v, axis};
    }

    private void step(Piece pc, World world) {
        pc.v.y -= (float) GRAVITY;
        pc.v.mul(AIR_DRAG);
        pc.p.add(pc.v);
        if (world != null) {
            BlockPos bp = BlockPos.ofFloored(pc.p.x, pc.p.y - 0.001, pc.p.z);
            BlockState st = world.getBlockState(bp);
            VoxelShape shape = st.getCollisionShape(world, bp);
            if (!shape.isEmpty()) {
                float top = (float) (bp.getY() + shape.getMax(Direction.Axis.Y));
                if (pc.p.y < top + GROUND_EPS) {
                    pc.p.y = top + GROUND_EPS;
                    if (pc.v.y < 0f) pc.v.y = -pc.v.y * GROUND_BOUNCE;
                    pc.v.x *= GROUND_FRICTION;
                    pc.v.z *= GROUND_FRICTION;
                    pc.w.mul(GROUND_FRICTION);
                }
            }
        }
        float ang = pc.w.length();
        if (ang > 1e-5f) {
            pc.q.premul(new Quaternionf().rotationAxis(ang, pc.w.x / ang, pc.w.y / ang, pc.w.z / ang));
        }
        pc.w.mul(AIR_DRAG);
    }

    /** Рисует каждую часть с её текущим переносом и вращением. Матрица c.m — камера, как у косметики. */
    void render(RenderContext c, VertexConsumerProvider.Immediate vcp) {
        if (renderFailed) return;
        try {
            renderPieces(c, vcp);
        } catch (Throwable t) {
            renderFailed = true;
            com.kitkatvisuals.KitKatVisualsClient.LOGGER.warn("Шахед: ошибка отрисовки частей тела", t);
            if (c.mc.inGameHud != null) {
                c.mc.inGameHud.getChatHud().addMessage(net.minecraft.text.Text.literal("Шахед: ошибка отрисовки частей: " + t));
            }
        }
    }

    private void renderPieces(RenderContext c, VertexConsumerProvider.Immediate vcp) {
        VertexConsumer vc = vcp.getBuffer(RenderLayer.getEntityCutoutNoCull(texture));
        for (Piece pc : pieces) {
            Matrix4f m = new Matrix4f().translate(pc.p).rotate(pc.q).mul(pc.rest0);
            MatrixStack ms = new MatrixStack();
            ms.multiplyPositionMatrix(new Matrix4f(c.m).mul(m));
            pc.part.render(ms, vc, light, OverlayTexture.DEFAULT_UV);
        }
        vcp.draw();
    }
}
