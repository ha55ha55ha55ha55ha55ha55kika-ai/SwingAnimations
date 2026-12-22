package com.kitkatvisuals.module;

import com.kitkatvisuals.event.AttackEvent;
import com.kitkatvisuals.event.EventBus;
import com.kitkatvisuals.render.Batch;
import com.kitkatvisuals.render.Projection;
import com.kitkatvisuals.render.Trig;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/** Hit Bubbles: в точке удара раздувается светящееся кольцо, повёрнутое к камере. */
public final class HitBubblesModule extends Module {
    private record Bubble(Vec3d pos, long born) {}

    private static final long LIFE = 500L;

    private final Setting.Num radius = add(new Setting.Num("radius", "Size", 0.8f, 0.3f, 2f, 0.1f));
    private final List<Bubble> bubbles = new ArrayList<>();

    public HitBubblesModule() {
        super("hit_bubbles", "HitBubbles", "render");
        EventBus.on(AttackEvent.class, e -> {
            if (!isEnabled() || !(e.target() instanceof LivingEntity le) || le.hurtTime > 0) return;
            if (bubbles.size() > 12) bubbles.remove(0);
            bubbles.add(new Bubble(new Vec3d(le.getX(), le.getY() + le.getHeight() * 0.6, le.getZ()), System.currentTimeMillis()));
        });
    }

    @Override
    public void onDisable() { bubbles.clear(); }

    @Override
    public boolean wantsWorldRender() { return !bubbles.isEmpty(); }

    @Override
    public void render(RenderContext c) {
        long now = System.currentTimeMillis();
        bubbles.removeIf(b -> now - b.born > LIFE);
        if (bubbles.isEmpty()) return;
        final int seg = 36;
        double[] cs = Trig.cos(seg);
        double[] sn = Trig.sin(seg);
        Vec3d cam = Projection.camPos();
        Batch.begin(true, true);
        Batch strip = Batch.strip();
        for (Bubble b : bubbles) {
            float t = (now - b.born) / (float) LIFE;
            double r = radius.value * (1.0 - Math.pow(1.0 - t, 3));
            // плоскость кольца перпендикулярна взгляду: центр сдвинут к камере, чтобы его не перекрывала сама цель
            Vec3d to = cam.subtract(b.pos).normalize();
            Vec3d right = to.crossProduct(new Vec3d(0, 1, 0));
            right = right.lengthSquared() < 1.0e-6 ? new Vec3d(1, 0, 0) : right.normalize();
            Vec3d up = right.crossProduct(to).normalize();
            Vec3d o = b.pos.add(to.multiply(0.5));
            int rgb = java.awt.Color.HSBtoRGB((now % 3000L) / 3000f, 0.55f, 1f) & 0xFFFFFF;
            float a = 1f - t;
            strip.restart();
            for (int i = 0; i <= seg; i++) {
                Vec3d dir = right.multiply(cs[i]).add(up.multiply(sn[i]));
                Vec3d in = o.add(dir.multiply(r * 0.6));
                Vec3d out = o.add(dir.multiply(r));
                strip.v(c.m, in.x, in.y, in.z, Batch.argb(rgb, 0f));
                strip.v(c.m, out.x, out.y, out.z, Batch.argb(rgb, 0.8f * a));
            }
        }
        strip.flush();
        Batch.end();
    }
}
