package com.kitkatvisuals.module;

import com.kitkatvisuals.event.AttackEvent;
import com.kitkatvisuals.event.EventBus;
import com.kitkatvisuals.gui.Hud;
import com.kitkatvisuals.gui.HudLayout;
import com.kitkatvisuals.gui.Ui;
import com.kitkatvisuals.util.Spring;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.Identifier;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;

import java.util.Locale;

/** Панель цели: здоровье (с пружинной анимацией), поглощение, броня и предметы в руках. */
public final class TargetHudModule extends Module {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int HEAD_SIZE = 22;
    private static final EquipmentSlot[] HANDS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};

    private final Setting.Mode style = add(new Setting.Mode("style", "Style", "Neon", "Ring", "Segments", "Classic"));
    private float ghost = 1f;           // «след урона»: белая полоса, догоняющая здоровье
    private long ghostAt;
    private final Setting.Mode source = add(new Setting.Mode("source", "Target", "Attacked", "Crosshair", "Both"));
    private final Setting.Num hold = add(new Setting.Num("hold", "Hold time (ms)", 3000f, 500f, 8000f, 100f));
    private final Setting.Bool armor = add(new Setting.Bool("armor", "Armor", true));
    private final Setting.Bool hands = add(new Setting.Bool("hands", "Held items", true));
    private final Setting.Bool head = add(new Setting.Bool("head", "Player head", true));
    private final Setting.Num scale = add(new Setting.Num("scale", "Scale", 0.75f, 0.5f, 1.5f, 0.05f));
    private final Setting.Num offX = add(new Setting.Num("x", "X offset", 60f, -300f, 300f, 5f));
    private final Setting.Num offY = add(new Setting.Num("y", "Y offset", 30f, -200f, 300f, 5f));

    private final HudLayout.Win win = HudLayout.win("target_hud");
    private LivingEntity target;
    private long lastSeen;
    private float shownHp = Float.NaN, shownAbs = Float.NaN;
    private String hpText = "";
    private LivingEntity nameFor;
    private String nameStr = "";
    private boolean headShown = true;
    private int armorShown = -1;
    private String armorStr = "";
    private final Spring hp = new Spring(1f, 160f, 20f);
    private final Spring appear = new Spring(0f, 150f, 18f);

    public TargetHudModule() {
        super("target_hud", "TargetHud", "hud");
        EventBus.on(AttackEvent.class, e -> {
            if (isEnabled() && !source.is("Crosshair")) select(e.target());
        });
    }

    @Override
    public void onDisable() {
        target = null;
        appear.snap(0f);
    }

    private static float frac(LivingEntity e) {
        return MathHelper.clamp(e.getHealth() / Math.max(1f, e.getMaxHealth()), 0f, 1f);
    }

    private void select(Entity e) {
        if (!(e instanceof LivingEntity le) || !le.isAlive()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (e == mc.player) return;
        if (le != target) {
            target = le;
            hp.snap(frac(le));
            ghost = frac(le);
            nameFor = null;
            shownHp = Float.NaN;
        }
        lastSeen = System.currentTimeMillis();
    }

    @Override
    public void tick(MinecraftClient mc) {
        if (source.is("Attacked")) return;
        Entity t = mc.targetedEntity;
        if (t != null) select(t);
    }

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.hudHidden) return;
        long now = System.currentTimeMillis();
        boolean show = target != null && target.isAlive() && !target.isRemoved() && now - lastSeen <= hold.value;
        appear.target = show ? 1f : 0f;
        float a = appear.update();
        boolean real = target != null && a >= 0.02f;
        if (!real) {
            if (!show) target = null;
            // Чат открыт: показываем окно на примере игрока, чтобы его можно было перетащить.
            if (!HudLayout.editing() || mc.player == null) return;
            a = 1f;
        }
        LivingEntity e = real ? target : mc.player;
        float max = Math.max(1f, e.getMaxHealth());
        float cur = e.getHealth();
        float abs = e.getAbsorptionAmount();
        hp.target = frac(e);
        float hf = hp.update();

        boolean extra = armor.value || hands.value;
        boolean showHead = head.value;
        float sc = scale.value;
        boolean classic = style.is("Classic");
        int w = classic ? 124 : style.is("Ring") ? 132 : 140;
        int h = classic ? (extra ? 44 : 30) : (extra ? 54 : 40);
        int pad = showHead ? 4 + HEAD_SIZE + 5 : 6;
        int x = ctx.getScaledWindowWidth() / 2 + (int) offX.value;
        int y = ctx.getScaledWindowHeight() / 2 + (int) offY.value;

        HudLayout.push(ctx, win);
        MatrixStack m = ctx.getMatrices();
        m.push();
        // Анимация появления вокруг центра панели, затем пользовательский масштаб от левого верхнего угла.
        float s = 0.85f + 0.15f * MathHelper.clamp(a, 0f, 1.15f);
        float pcx = x + w * sc / 2f;
        float pcy = y + h * sc / 2f;
        m.translate(pcx, pcy, 0f);
        m.scale(s, s, 1f);
        m.translate(-pcx, -pcy, 0f);
        m.translate(x, y, 0f);
        m.scale(sc, sc, 1f);
        m.translate(-x, -y, 0f);

        float dt = Math.min(100L, now - ghostAt) / 1000f;
        ghostAt = now;
        ghost = hf >= ghost ? hf : Math.max(hf, ghost - dt * 0.6f);
        if (!classic) {
            drawStyled(ctx, e, x, y, w, h, hf, cur, abs, now);
            m.pop();
            HudLayout.pop(ctx, win, x, y, Math.round(w * sc), Math.round(h * sc));
            return;
        }

        Hud.panel(ctx, x, y, w, h);
        if (cur != shownHp || abs != shownAbs) {
            shownHp = cur;
            shownAbs = abs;
            hpText = String.format(Locale.ROOT, "%.1f", cur) + (abs > 0.05f ? String.format(Locale.ROOT, " +%.1f", abs) : "");
            nameFor = null;
        }
        if (headShown != showHead) {
            headShown = showHead;
            nameFor = null;
        }
        if (nameFor != e) {
            nameFor = e;
            nameStr = Ui.tr().trimToWidth(e.getName().getString(), w - pad - 5 - Hud.w(hpText) - 4);
        }
        int color = Hud.hpColor(hf);
        if (showHead) drawHead(ctx, e, x + 4, y + 4, HEAD_SIZE);
        Hud.textRight(ctx, hpText, x + w - 5, y + 6, color);
        Hud.text(ctx, nameStr, x + pad, y + 6, Ui.TEXT);
        Hud.bar(ctx, x + pad, y + 17, w - pad - 5, 4, hf, color);
        if (abs > 0.05f) {
            int aw = Math.round((w - pad - 5) * MathHelper.clamp(abs / max, 0f, 1f));
            ctx.fill(x + pad, y + 22, x + pad + aw, y + 24, 0xFFFFD24A);
        }
        if (extra) {
            int ix = x + 5;
            int iy = y + 29;
            if (armor.value) {
                for (EquipmentSlot slot : ARMOR) ix = slot(ctx, e.getEquippedStack(slot), ix, iy);
            }
            if (hands.value) {
                if (armor.value) ix += 4;
                for (EquipmentSlot slot : HANDS) ix = slot(ctx, e.getEquippedStack(slot), ix, iy);
            }
            int ar = e.getArmor();
            if (ar != armorShown) {
                armorShown = ar;
                armorStr = "AR " + ar;
            }
            Hud.textRight(ctx, armorStr, x + w - 5, iy + 2, Ui.TEXT_DIM);
        }
        m.pop();
        HudLayout.pop(ctx, win, x, y, Math.round(w * sc), Math.round(h * sc));
    }

    /** Стили Neon, Ring и Segments. Панель: голова, имя, здоровье; снизу по желанию броня и руки. */
    private void drawStyled(DrawContext ctx, LivingEntity e, int x, int y, int w, int h, float hf, float cur, float abs, long now) {
        int color = Hud.hpColor(hf);
        float hue = (now % 4000L) / 4000f;
        Ui.rect(ctx, x, y, w, h, 8, 0xE6101018);
        if (style.is("Neon")) {                                   // переливающиеся верхняя и нижняя кромки
            for (int i = 8; i < w - 8; i++) {
                int c = 0xFF000000 | java.awt.Color.HSBtoRGB(hue + i / (float) w * 0.5f, 0.75f, 1f);
                ctx.fill(x + i, y, x + i + 1, y + 2, c);
                ctx.fill(x + i, y + h - 1, x + i + 1, y + h, c);
            }
        }
        int hs = head.value ? 28 : 0;
        int tx = x + 6 + (hs > 0 ? hs + (style.is("Ring") ? 12 : 7) : 0);
        if (hs > 0) {
            if (style.is("Ring")) {                               // круговая шкала здоровья вокруг головы
                int cx = x + 6 + 3 + hs / 2;
                int cy = y + 6 + hs / 2;
                drawHead(ctx, e, cx - 10, cy - 10, 20);
                for (int i = 0; i < 64; i++) {
                    double ang = -Math.PI / 2 + i / 64.0 * Math.PI * 2;
                    int dx = cx + (int) Math.round(Math.cos(ang) * 17);
                    int dy = cy + (int) Math.round(Math.sin(ang) * 17);
                    float at = i / 64f;
                    ctx.fill(dx - 1, dy - 1, dx + 1, dy + 1, at < hf ? color : at < ghost ? 0xFFFFFFFF : 0x40FFFFFF);
                }
            } else {
                drawHead(ctx, e, x + 6, y + 6, hs);
            }
        }
        String num = String.format(Locale.ROOT, "%.1f", cur) + (abs > 0.05f ? String.format(Locale.ROOT, " +%.1f", abs) : "");
        Hud.text(ctx, Ui.tr().trimToWidth(e.getName().getString(), x + w - 6 - tx), tx, y + 7, Ui.TEXT);
        Hud.text(ctx, num + " HP", tx, y + 18, color);
        int bw = x + w - 6 - tx;
        if (style.is("Segments")) {                               // 10 делений по 10% здоровья
            for (int i = 0; i < 10; i++) {
                int a = tx + i * bw / 10;
                int b = tx + (i + 1) * bw / 10 - 1;
                ctx.fill(a, y + 29, b, y + 35, i < Math.ceil(hf * 10 - 0.001f) ? color : i < Math.ceil(ghost * 10 - 0.001f) ? 0xFFFFFFFF : 0x33FFFFFF);
            }
        } else if (style.is("Neon")) {
            ctx.fill(tx, y + 29, tx + bw, y + 35, 0x33FFFFFF);
            ctx.fill(tx, y + 29, tx + Math.round(bw * ghost), y + 35, 0xCCFFFFFF);
            int fill = Math.round(bw * hf);
            for (int i = 0; i < fill; i++) {
                ctx.fill(tx + i, y + 29, tx + i + 1, y + 35, 0xFF000000 | java.awt.Color.HSBtoRGB(hue + i / (float) bw * 0.35f, 0.7f, 1f));
            }
        }
        if (armor.value || hands.value) {
            int ix = x + 6;
            if (armor.value) {
                for (EquipmentSlot slot : ARMOR) ix = slot(ctx, e.getEquippedStack(slot), ix, y + 39);
            }
            if (hands.value) {
                if (armor.value) ix += 4;
                for (EquipmentSlot slot : HANDS) ix = slot(ctx, e.getEquippedStack(slot), ix, y + 39);
            }
        }
    }

    /** Лицо игрока (слой лица + слой шапки из скина). Для не-игроков: тёмная плашка с «?». */
    private static void drawHead(DrawContext ctx, LivingEntity e, int x, int y, int size) {
        if (e instanceof AbstractClientPlayerEntity p) {
            Identifier tex = p.getSkinTextures().texture();
            ctx.drawTexture(RenderLayer::getGuiTextured, tex, x, y, 8f, 8f, size, size, 8, 8, 64, 64);
            ctx.drawTexture(RenderLayer::getGuiTextured, tex, x, y, 40f, 8f, size, size, 8, 8, 64, 64);
        } else {
            ctx.fill(x, y, x + size, y + size, 0xFF23242F);
            Hud.text(ctx, "?", x + (size - Hud.w("?")) / 2, y + (size - 8) / 2, Ui.TEXT_DIM);
        }
        if (e.hurtTime > 0) {
            int al = Math.min(130, e.hurtTime * 20);
            ctx.fill(x, y, x + size, y + size, (al << 24) | 0xFF2020);
        }
        Ui.outline(ctx, x - 1, y - 1, size + 2, size + 2, 2, 0x40FFFFFF);
    }

    private static int slot(DrawContext ctx, ItemStack st, int x, int y) {
        MatrixStack m = ctx.getMatrices();
        m.push();
        m.translate(x, y, 0f);
        m.scale(0.75f, 0.75f, 1f);
        drawStack(ctx, st, 0, 0);
        m.pop();
        return x + 14;
    }

    private static void drawStack(DrawContext ctx, ItemStack st, int x, int y) {
        if (st.isEmpty()) {
            ctx.fill(x, y, x + 16, y + 16, 0x22FFFFFF);
            return;
        }
        ctx.drawItem(st, x, y);
        ctx.drawStackOverlay(Ui.tr(), st, x, y);
    }
}
