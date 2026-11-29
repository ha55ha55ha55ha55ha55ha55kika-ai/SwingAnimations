package com.kitkatvisuals.module;

import com.kitkatvisuals.gui.Hud;
import com.kitkatvisuals.gui.Ui;
import com.kitkatvisuals.render.Batch;
import com.kitkatvisuals.render.Projection;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.TntEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * CannonPrediction: траектория динамита из «Тнт-Пушки» (HolyWorld) и подсветка блока, в который он прилетит.
 *
 * Берёшь пушку в руку и наводишься на блок: мод считает, где она встанет (как обычный раздатчик, лицом к игроку),
 * куда будет смотреть дуло, и рисует полёт TNT. На HolyWorld он летит по прямой, поэтому по умолчанию
 * гравитация 0 и сопротивления нет (настраивается: ваниль это 0.04 и 0.98).
 * Взрыв в воздухе по запалу НЕ учитывается: линия идёт до первого блока.
 *
 * Скорость запуска на сервере неизвестна, поэтому она настраивается и сама подстраивается: как только рядом с
 * раздатчиком появляется настоящий динамит, мод читает его стартовую скорость и запоминает (настройка «Calibrate»).
 *
 * Только клиент и только отрисовка: пакеты и геймплей не затрагиваются.
 */
public final class CannonPredictionModule extends Module {
    private static final int MAXP = 400;
    /** Половина высоты хитбокса TNT (0.98 / 2): центр динамита над его «ногами». */
    private static final double HALF = 0.49;

    private final Setting.Mode aim = add(new Setting.Mode("aim", "Direction", "Block facing", "Look direction"));
    private final Setting.Bool flip = add(new Setting.Bool("flip", "Reverse direction", false));
    private final Setting.Num speed = add(new Setting.Num("speed", "Launch speed (blocks/tick)", 0.25f, 0.02f, 4f, 0.01f));
    private final Setting.Num lift = add(new Setting.Num("lift", "Launch lift (blocks/tick)", 0f, -1f, 2f, 0.01f));
    private final Setting.Num gravity = add(new Setting.Num("gravity", "Gravity (0 = straight line)", 0f, 0f, 0.1f, 0.005f));
    private final Setting.Num drag = add(new Setting.Num("drag", "Air drag (1 = none)", 1f, 0.9f, 1f, 0.005f));
    private final Setting.Bool learn = add(new Setting.Bool("learn", "Calibrate from real shots", true));
    private final Setting.Bool blockBox = add(new Setting.Bool("block_box", "Highlight landing block", true));
    private final Setting.Num width = add(new Setting.Num("width", "Beam width", 0.05f, 0.02f, 0.2f, 0.01f));
    private final Setting.Num glow = add(new Setting.Num("glow", "Glow", 1f, 0.2f, 2f, 0.1f));
    private final Setting.Bool xray = add(new Setting.Bool("xray", "Show through blocks", false));
    private final Setting.Bool hudInfo = add(new Setting.Bool("hud", "Info on screen", true));
    private final ColorSettings color = new ColorSettings(this);

    // результат симуляции
    private final double[] px = new double[MAXP + 3], py = new double[MAXP + 3], pz = new double[MAXP + 3];
    private final float[] qx = new float[MAXP + 3], qy = new float[MAXP + 3], qz = new float[MAXP + 3];
    private final float[] al = new float[MAXP + 3];
    private int n;
    private boolean hit;
    private BlockPos hitPos = BlockPos.ORIGIN;
    private double hx, hy, hz;
    private double flightTicks;
    private double hitDist;
    private boolean valid;
    private long lastRender;
    private final float[] projOut = new float[2];

    private final Set<Integer> seen = new HashSet<>();

    public CannonPredictionModule() {
        super("cannon_prediction", "CannonPrediction", "render");
    }

    @Override
    public void onDisable() {
        valid = false;
        seen.clear();
    }

    // ---------------- выбор предмета ----------------

    private static boolean isCannon(ItemStack st) {
        if (st.isEmpty() || st.getItem() != Items.DISPENSER) return false;
        String name = st.getName().getString().toLowerCase(Locale.ROOT);
        return name.contains("пушк") || name.contains("cannon");
    }

    private static boolean holdsCannon(ClientPlayerEntity p) {
        return isCannon(p.getStackInHand(Hand.MAIN_HAND)) || isCannon(p.getStackInHand(Hand.OFF_HAND));
    }

    private static BlockHitResult target(MinecraftClient mc) {
        HitResult h = mc.crosshairTarget;
        if (h instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK) return b;
        return null;
    }

    @Override
    public boolean wantsWorldRender() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        return p != null && mc.world != null && holdsCannon(p) && target(mc) != null;
    }

    // ---------------- калибровка по настоящим выстрелам ----------------

    @Override
    public void tick(MinecraftClient mc) {
        ClientWorld w = mc.world;
        ClientPlayerEntity p = mc.player;
        if (!learn.value || w == null || p == null) return;
        for (Entity e : w.getEntities()) {
            if (!(e instanceof TntEntity t) || t.age > 1) continue;
            if (!seen.add(t.getId())) continue;
            if (t.squaredDistanceTo(p) > 100.0) continue;
            if (!dispenserNear(w, t.getBlockPos())) continue;
            Vec3d v = t.getVelocity();
            double h = Math.sqrt(v.x * v.x + v.z * v.z);
            if (h < 0.05) continue; // почти вертикальный выстрел: горизонтальную скорость не выучить
            speed.set((float) h);
            lift.set((float) v.y);
        }
        if (seen.size() > 512) seen.clear();
    }

    private static boolean dispenserNear(ClientWorld w, BlockPos c) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    if (w.getBlockState(m).isOf(Blocks.DISPENSER)) return true;
                }
            }
        }
        return false;
    }

    // ---------------- симуляция ----------------

    private void addPoint(double x, double y, double z) {
        if (n >= px.length) return;
        px[n] = x;
        py[n] = y;
        pz[n] = z;
        n++;
    }

    private void simulate(ClientPlayerEntity p, ClientWorld w, BlockHitResult bh, float td) {
        double dx, dy, dz;
        Direction face = null;
        if (aim.is("Look direction")) {
            Vec3d l = p.getRotationVec(td);
            dx = l.x;
            dy = l.y;
            dz = l.z;
        } else {
            // раздатчик ставится дулом к игроку: FACING = противоположное направление взгляда
            face = Direction.getEntityFacingOrder(p)[0].getOpposite();
            dx = face.getOffsetX();
            dy = face.getOffsetY();
            dz = face.getOffsetZ();
        }
        if (flip.value) {
            dx = -dx;
            dy = -dy;
            dz = -dz;
            if (face != null) face = face.getOpposite();
        }

        BlockPos place = bh.getBlockPos().offset(bh.getSide());
        double x, y, z;
        if (face != null) {
            BlockPos front = place.offset(face);
            x = front.getX() + 0.5;
            y = front.getY() + HALF;
            z = front.getZ() + 0.5;
        } else {
            x = place.getX() + 0.5 + dx * 0.8;
            y = place.getY() + 0.5 + dy * 0.8;
            z = place.getZ() + 0.5 + dz * 0.8;
        }
        double sx0 = x, sz0 = z;

        double vx = dx * speed.value;
        double vy = dy * speed.value + lift.value;
        double vz = dz * speed.value;

        n = 0;
        hit = false;
        flightTicks = 0;
        for (int i = 0; i < MAXP; i++) {
            addPoint(x, y, z);
            // порядок как в TntEntity.tick(): гравитация, сдвиг, сопротивление (по умолчанию выключены)
            vy -= gravity.value;
            Vec3d from = new Vec3d(x, y, z);
            Vec3d to = new Vec3d(x + vx, y + vy, z + vz);
            BlockHitResult r = w.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE, p));
            if (r.getType() != HitResult.Type.MISS) {
                Vec3d hp = r.getPos();
                addPoint(hp.x, hp.y, hp.z);
                hit = true;
                hitPos = r.getBlockPos();
                hx = hp.x;
                hy = hp.y;
                hz = hp.z;
                double seg = from.distanceTo(to);
                flightTicks = i + from.distanceTo(hp) / Math.max(seg, 1e-6);
                break;
            }
            x += vx;
            y += vy;
            z += vz;
            vx *= drag.value;
            vy *= drag.value;
            vz *= drag.value;
            flightTicks = i + 1;
            if (y < w.getBottomY() - 8) break;
        }
        double ex = (hit ? hx : px[Math.max(0, n - 1)]) - sx0;
        double ez = (hit ? hz : pz[Math.max(0, n - 1)]) - sz0;
        hitDist = Math.sqrt(ex * ex + ez * ez);
    }

    // ---------------- мировой рендер ----------------

    @Override
    public void render(RenderContext c) {
        valid = false;
        ClientPlayerEntity p = c.mc.player;
        ClientWorld w = c.mc.world;
        if (p == null || w == null || !holdsCannon(p)) return;
        BlockHitResult bh = target(c.mc);
        if (bh == null) return;
        simulate(p, w, bh, c.tickDelta);
        if (n < 2) return;
        valid = true;
        lastRender = c.now;

        Vec3d cam = c.camera.getPos();
        int rgb = color.rgb(c.now, 0f);
        int hitRgb = hit ? Batch.mix(rgb, 0xFF5555, 0.6f) : rgb;
        float hw = width.value;
        float g = glow.value;
        float tsec = (c.now % 100000L) / 1000f;

        double total = 0;
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            double tx = px[b] - px[a], ty = py[b] - py[a], tz = pz[b] - pz[a];
            double vx = px[i] - cam.x, vy = py[i] - cam.y, vz = pz[i] - cam.z;
            double ox = ty * vz - tz * vy, oy = tz * vx - tx * vz, oz = tx * vy - ty * vx;
            double ol = Math.sqrt(ox * ox + oy * oy + oz * oz);
            if (ol < 1e-9) { ox = 0; oy = 1; oz = 0; ol = 1; }
            qx[i] = (float) (ox / ol);
            qy[i] = (float) (oy / ol);
            qz[i] = (float) (oz / ol);
            if (i > 0) {
                double ddx = px[i] - px[i - 1], ddy = py[i] - py[i - 1], ddz = pz[i] - pz[i - 1];
                total += Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
            }
            double camDist = Math.sqrt(vx * vx + vy * vy + vz * vz);
            float fadeIn = MathHelper.clamp((float) (camDist - 1.0) / 3f, 0f, 1f);
            float pulse = 0.7f + 0.3f * (float) Math.sin(total * 1.8 - tsec * 8.0);
            al[i] = fadeIn * pulse;
        }

        Batch.begin(!xray.value, true);
        Batch glowStrip = Batch.strip();
        float gw = hw * 3.4f;
        for (int row = 0; row < 2; row++) {
            glowStrip.restart();
            for (int i = 0; i < n; i++) {
                float a = al[i] * 0.3f * g;
                if (row == 0) {
                    glowStrip.v(c.m, px[i] - qx[i] * gw, py[i] - qy[i] * gw, pz[i] - qz[i] * gw, Batch.argb(rgb, 0f));
                    glowStrip.v(c.m, px[i], py[i], pz[i], Batch.argb(rgb, a));
                } else {
                    glowStrip.v(c.m, px[i], py[i], pz[i], Batch.argb(rgb, a));
                    glowStrip.v(c.m, px[i] + qx[i] * gw, py[i] + qy[i] * gw, pz[i] + qz[i] * gw, Batch.argb(rgb, 0f));
                }
            }
        }
        glowStrip.flush();

        Batch core = Batch.strip();
        int coreRgb = Batch.mix(rgb, 0xFFFFFF, 0.65f);
        for (int row = 0; row < 2; row++) {
            core.restart();
            for (int i = 0; i < n; i++) {
                float a = al[i];
                if (row == 0) {
                    core.v(c.m, px[i] - qx[i] * hw, py[i] - qy[i] * hw, pz[i] - qz[i] * hw, Batch.argb(coreRgb, a * 0.15f));
                    core.v(c.m, px[i], py[i], pz[i], Batch.argb(coreRgb, a * 0.95f));
                } else {
                    core.v(c.m, px[i], py[i], pz[i], Batch.argb(coreRgb, a * 0.95f));
                    core.v(c.m, px[i] + qx[i] * hw, py[i] + qy[i] * hw, pz[i] + qz[i] * hw, Batch.argb(coreRgb, a * 0.15f));
                }
            }
        }
        core.flush();

        Batch t = Batch.triangles();
        if (hit && blockBox.value) {
            double e = 0.004;
            Box b = new Box(hitPos.getX() - e, hitPos.getY() - e, hitPos.getZ() - e,
                    hitPos.getX() + 1 + e, hitPos.getY() + 1 + e, hitPos.getZ() + 1 + e);
            drawBox(t, c, b, hitRgb, cam);
        }
        t.flush();
        Batch.end();
    }

    /** Полупрозрачные грани и светящиеся рёбра блока приземления. */
    private void drawBox(Batch t, RenderContext c, Box b, int rgb, Vec3d cam) {
        double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
        int fill = Batch.argb(rgb, 0.18f);
        face(t, c, fill, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
        face(t, c, fill, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1);
        face(t, c, fill, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0);
        face(t, c, fill, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
        face(t, c, fill, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
        face(t, c, fill, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0);
        int edge = Batch.argb(rgb, 0.95f);
        double w = 0.015;
        for (int i = 0; i < 4; i++) {
            double ex = (i & 1) == 0 ? x0 : x1, ez = (i & 2) == 0 ? z0 : z1;
            ribbon(t, c, cam, ex, y0, ez, ex, y1, ez, w, edge);
        }
        for (int i = 0; i < 4; i++) {
            double ey = (i & 1) == 0 ? y0 : y1, ez = (i & 2) == 0 ? z0 : z1;
            ribbon(t, c, cam, x0, ey, ez, x1, ey, ez, w, edge);
        }
        for (int i = 0; i < 4; i++) {
            double ex = (i & 1) == 0 ? x0 : x1, ey = (i & 2) == 0 ? y0 : y1;
            ribbon(t, c, cam, ex, ey, z0, ex, ey, z1, w, edge);
        }
    }

    private static void face(Batch t, RenderContext c, int col, double ax, double ay, double az, double bx, double by, double bz,
                             double cx, double cy, double cz, double dx, double dy, double dz) {
        t.v(c.m, ax, ay, az, col);
        t.v(c.m, bx, by, bz, col);
        t.v(c.m, cx, cy, cz, col);
        t.v(c.m, ax, ay, az, col);
        t.v(c.m, cx, cy, cz, col);
        t.v(c.m, dx, dy, dz, col);
    }

    private static void ribbon(Batch t, RenderContext c, Vec3d cam, double x0, double y0, double z0,
                               double x1, double y1, double z1, double w, int col) {
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        double mx = (x0 + x1) * 0.5 - cam.x, my = (y0 + y1) * 0.5 - cam.y, mz = (z0 + z1) * 0.5 - cam.z;
        double sx = dy * mz - dz * my, sy = dz * mx - dx * mz, sz = dx * my - dy * mx;
        double l = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (l < 1e-9) return;
        double k = w / l;
        sx *= k; sy *= k; sz *= k;
        t.v(c.m, x0 - sx, y0 - sy, z0 - sz, col);
        t.v(c.m, x0 + sx, y0 + sy, z0 + sz, col);
        t.v(c.m, x1 + sx, y1 + sy, z1 + sz, col);
        t.v(c.m, x0 - sx, y0 - sy, z0 - sz, col);
        t.v(c.m, x1 + sx, y1 + sy, z1 + sz, col);
        t.v(c.m, x1 - sx, y1 - sy, z1 - sz, col);
    }

    // ---------------- экран ----------------

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!hudInfo.value || !valid || !hit || mc.options.hudHidden || System.currentTimeMillis() - lastRender > 150L) return;
        int sw = ctx.getScaledWindowWidth();
        int sh = ctx.getScaledWindowHeight();
        if (!Projection.project(hx, hy, hz, projOut, sw, sh)) return;
        String line = String.format(Locale.ROOT, "%.1f m  %.1f s", hitDist, flightTicks / 20.0);
        String pos = hitPos.getX() + " " + hitPos.getY() + " " + hitPos.getZ();
        int w = Math.max(Hud.w(line), Hud.w(pos)) + 10;
        int x = MathHelper.clamp(Math.round(projOut[0]) + 10, 4, sw - w - 4);
        int y = MathHelper.clamp(Math.round(projOut[1]) - 16, 4, sh - 28);
        ctx.fill(x, y, x + w, y + 22, 0xA0000000);
        ctx.fill(x, y, x + 2, y + 22, Ui.ACCENT);
        Hud.text(ctx, line, x + 6, y + 3, Ui.TEXT);
        Hud.text(ctx, pos, x + 6, y + 12, Ui.TEXT_DIM);
    }
}
