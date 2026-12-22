package com.kitkatvisuals.module;

import com.kitkatvisuals.event.AttackEvent;
import com.kitkatvisuals.event.EventBus;
import com.kitkatvisuals.gui.Hud;
import com.kitkatvisuals.render.Projection;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** Цифры урона: всплывают над целью, когда после твоего удара у неё убавилось здоровье (по данным клиента). */
public final class DamageNumbersModule extends Module {
    private static final class Watched {
        float hp;
        long until;
    }

    private record Number(double x, double y, double z, String text, int color, float size, long born) {}

    private static final long LIFE = 900L;

    private final Setting.Num size = add(new Setting.Num("size", "Size", 1.2f, 0.6f, 2.5f, 0.1f));
    private final Map<LivingEntity, Watched> watched = new HashMap<>();
    private final List<Number> numbers = new ArrayList<>();
    private final Random random = new Random();
    private final float[] scr = new float[4];

    public DamageNumbersModule() {
        super("damage_numbers", "DamageNumbers", "hud");
        EventBus.on(AttackEvent.class, e -> {
            if (!isEnabled() || !(e.target() instanceof LivingEntity le)) return;
            Watched w = watched.computeIfAbsent(le, k -> {
                Watched n = new Watched();
                n.hp = le.getHealth() + le.getAbsorptionAmount();
                return n;
            });
            w.until = System.currentTimeMillis() + 3000L;
        });
    }

    @Override
    public void onDisable() {
        watched.clear();
        numbers.clear();
    }

    @Override
    public boolean wantsWorldRender() { return isEnabled(); }     // чтобы Projection получал матрицы камеры

    @Override
    public void tick(MinecraftClient mc) {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<LivingEntity, Watched>> it = watched.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<LivingEntity, Watched> en = it.next();
            LivingEntity e = en.getKey();
            Watched w = en.getValue();
            float hp = e.getHealth() + e.getAbsorptionAmount();
            float diff = w.hp - hp;
            if (diff > 0.05f) {
                numbers.add(new Number(e.getX() + (random.nextDouble() - 0.5) * 0.8, e.getY() + e.getHeight() * 0.8,
                        e.getZ() + (random.nextDouble() - 0.5) * 0.8, String.format(Locale.ROOT, "-%.1f", diff),
                        diff >= 8f ? 0xFF3B3B : diff >= 4f ? 0xFFA53B : 0xFFFFFF, diff >= 8f ? 1.4f : 1f, now));
            }
            w.hp = hp;
            if (now > w.until || e.isRemoved()) it.remove();
        }
        numbers.removeIf(n -> now - n.born > LIFE);
    }

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.hudHidden || !Projection.valid()) return;
        long now = System.currentTimeMillis();
        MatrixStack m = ctx.getMatrices();
        for (Number n : numbers) {
            float t = (now - n.born) / (float) LIFE;
            if (t >= 1f) continue;
            if (!Projection.project(n.x, n.y + t * 0.8, n.z, scr, ctx.getScaledWindowWidth(), ctx.getScaledWindowHeight())) continue;
            float pop = t < 0.15f ? 0.6f + t / 0.15f * 0.6f : t < 0.3f ? 1.2f - (t - 0.15f) / 0.15f * 0.2f : 1f;
            float s = size.value * n.size * pop;
            int alpha = t < 0.6f ? 255 : Math.max(8, (int) (255 * (1f - (t - 0.6f) / 0.4f)));
            m.push();
            m.translate(scr[0], scr[1], 0f);
            m.scale(s, s, 1f);
            Hud.text(ctx, n.text, -Hud.w(n.text) / 2, -4, (alpha << 24) | n.color);
            m.pop();
        }
    }
}
