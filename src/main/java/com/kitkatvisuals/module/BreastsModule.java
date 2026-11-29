package com.kitkatvisuals.module;

import com.kitkatvisuals.breasts.BreastFeatureRenderer;
import com.kitkatvisuals.breasts.BreastPhysics;
import com.kitkatvisuals.breasts.BreastRenderData;
import com.kitkatvisuals.link.ClientLink;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Breasts: грудь на модели игрока с физикой (подпрыгивание при беге/прыжке/ударах, покачивание при поворотах).
 * Порт Wildfire's Female Gender Mod (LGPL-3.0, (c) WildfireRomeo) под 1.21.4. Только картинка на клиенте:
 * на игровой сервер ничего не отправляется. Размер вашей груди уходит через реле ClientLink (вместе с косметикой) только
 * другим игрокам с модом, и они видят её, если у них включено «Show on other Visual users». Отключить отправку: «Share».
 */
public final class BreastsModule extends Module {
    // --- шаблон размера (1..6): один выбор выставляет размер, форму и физику ---
    private final Setting.Mode preset = add(new Setting.Mode("preset", "Size preset", "Custom", "1", "2", "3", "4", "5", "6"));
    /** Скрытая настройка: какой шаблон уже применён (чтобы не затирать ручные значения при каждом запуске). */
    private final Setting.Str presetApplied = add(new Setting.Str("preset_applied", "Preset applied", "Custom"));
    // --- размер и форма ---
    private final Setting.Num size = add(new Setting.Num("size", "Bust size", 0.6f, 0f, 1.5f, 0.01f));
    private final Setting.Num scale = add(new Setting.Num("scale", "Scale", 1f, 0.5f, 3f, 0.05f));
    private final Setting.Num width = add(new Setting.Num("width", "Width", 1f, 0.5f, 2f, 0.05f));
    private final Setting.Num height = add(new Setting.Num("height", "Height", 1f, 0.5f, 2f, 0.05f));
    private final Setting.Num depth = add(new Setting.Num("depth", "Projection (depth)", 1f, 0.5f, 3f, 0.05f));
    private final Setting.Num cleavage = add(new Setting.Num("cleavage", "Cleavage", 0f, 0f, 0.3f, 0.005f));
    private final Setting.Num tilt = add(new Setting.Num("tilt", "Tilt (deg)", 0f, -20f, 20f, 1f));
    private final Setting.Num sag = add(new Setting.Num("sag", "Sag", 0f, 0f, 1f, 0.05f));
    // --- положение ---
    private final Setting.Num offX = add(new Setting.Num("off_x", "Offset X", 0f, -1f, 1f, 0.1f));
    private final Setting.Num offY = add(new Setting.Num("off_y", "Offset Y", 0f, -1f, 1f, 0.1f));
    private final Setting.Num offZ = add(new Setting.Num("off_z", "Offset Z", 0f, -1f, 0f, 0.1f));
    // --- физика ---
    private final Setting.Bool physics = add(new Setting.Bool("physics", "Physics", true));
    private final Setting.Num bounce = add(new Setting.Num("bounce", "Bounce", 0.333f, 0f, 1f, 0.01f).<Setting.Num>visibleWhen(() -> this.physics.value));
    private final Setting.Num floppiness = add(new Setting.Num("floppiness", "Floppiness", 0.75f, 0.25f, 1f, 0.01f).<Setting.Num>visibleWhen(() -> this.physics.value));
    private final Setting.Num bounceY = add(new Setting.Num("bounce_y", "Vertical bounce", 1f, 0f, 3f, 0.05f).<Setting.Num>visibleWhen(() -> this.physics.value));
    private final Setting.Num swayX = add(new Setting.Num("sway_x", "Side sway", 1f, 0f, 3f, 0.05f).<Setting.Num>visibleWhen(() -> this.physics.value));
    private final Setting.Num swayRot = add(new Setting.Num("sway_rot", "Turn sway", 1f, 0f, 3f, 0.05f).<Setting.Num>visibleWhen(() -> this.physics.value));
    private final Setting.Bool breathing = add(new Setting.Bool("breathing", "Breathing", true));
    private final Setting.Num breathAmp = add(new Setting.Num("breath_amp", "Breathing strength", 1f, 0.2f, 4f, 0.1f).<Setting.Num>visibleWhen(() -> this.breathing.value));
    // --- вид и отправка ---
    private final Setting.Bool jacket = add(new Setting.Bool("jacket", "Clothing layer", true));
    private final Setting.Bool share = add(new Setting.Bool("share", "Share with other Visual users", true));
    private final Setting.Bool showOthers = add(new Setting.Bool("show_others", "Show on other Visual users", true));
    private final Setting.Bool clip = add(new Setting.Bool("clip", "Don't poke through the back", true));
    private final Setting.Bool showInArmor = add(new Setting.Bool("show_in_armor", "Show over chestplate", false));

    /** Шаблоны размеров 1..6: {size, scale, width, height, depth, cleavage, sag, tilt, bounce, floppiness}. Смещения не трогаем. */
    private static final float[][] PRESETS = {
            {0.30f, 0.85f, 0.95f, 0.90f, 0.80f, 0.00f, 0.00f, 0f, 0.20f, 0.60f},
            {0.45f, 0.95f, 1.00f, 0.95f, 0.90f, 0.02f, 0.00f, 0f, 0.27f, 0.65f},
            {0.60f, 1.00f, 1.00f, 1.00f, 1.00f, 0.03f, 0.05f, 0f, 0.333f, 0.75f},
            {0.75f, 1.10f, 1.05f, 1.05f, 1.10f, 0.04f, 0.10f, 0f, 0.40f, 0.80f},
            {0.90f, 1.20f, 1.10f, 1.10f, 1.20f, 0.05f, 0.15f, 0f, 0.48f, 0.85f},
            {1.10f, 1.30f, 1.15f, 1.20f, 1.30f, 0.06f, 0.20f, 0f, 0.55f, 0.90f},
    };

    /** Если выбран новый шаблон, выставляет все значения. Выбор «Custom» ничего не меняет. */
    private void applyPreset() {
        String cur = preset.get();
        if (cur.equals(presetApplied.value)) return;
        presetApplied.value = cur;
        int i = preset.index - 1;
        if (i < 0 || i >= PRESETS.length) return;
        float[] v = PRESETS[i];
        size.set(v[0]);
        scale.set(v[1]);
        width.set(v[2]);
        height.set(v[3]);
        depth.set(v[4]);
        cleavage.set(v[5]);
        sag.set(v[6]);
        tilt.set(v[7]);
        bounce.set(v[8]);
        floppiness.set(v[9]);
    }

    private final Map<Integer, BreastPhysics> states = new HashMap<>();
    private final Map<UUID, Cached> remote = new HashMap<>();

    /** Форма груди другого игрока (то, что он отправляет). Физика и вид движения считаются по вашим настройкам. */
    private record Remote(float size, float cleavage, boolean jacket, float scale, float width, float height,
                          float depth, float tilt, float sag) {}

    private record Cached(String raw, Remote value) {}
    private Object lastWorld;
    private int cleanTimer;
    private static boolean registered;

    public BreastsModule() {
        super("breasts", "Breasts", "player");
        registerRenderer();
    }

    /** Один раз вешает слой на все рендереры игроков (обычный и slim). */
    @SuppressWarnings("unchecked")
    private static synchronized void registerRenderer() {
        if (registered) return;
        registered = true;
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, ctx) -> {
            if (renderer instanceof PlayerEntityRenderer pr) {
                helper.register(new BreastFeatureRenderer(
                        (FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel>) (Object) pr));
            }
        });
    }

    /**
     * Записи для строки косметики (её передаёт реле; у каждой записи ровно 4 числа, поэтому форма разложена на три):
     * breasts = 1 + размер, вырез x 10, слой одежды (0/1), 0;
     * breasts_b = масштаб, ширина, высота, глубина;
     * breasts_c = 1, наклон (градусы), обвисание, 0.
     * Пустая строка: не отправляем (модуль выключен, отправка отключена или размер 0).
     */
    public String shareItem() {
        if (!isEnabled() || !share.value || size.value <= 0f) return "";
        return String.format(Locale.ROOT, "breasts=1,%.3f,%.2f,%d,0;breasts_b=1,%.2f,%.2f,%.2f,%.2f;breasts_c=1,1,%.1f,%.2f,0",
                1f + size.value, cleavage.value * 10f, jacket.value ? 1 : 0,
                scale.value, width.value, height.value, depth.value,
                tilt.value, sag.value);
    }

    /** Грудь другого игрока с модом из его строки косметики или null, если он её не отправляет. */
    private Remote remoteOf(UUID id) {
        String raw = ClientLink.cosmeticsOf(id);
        if (raw.isEmpty()) return null;
        Cached c = remote.get(id);
        if (c != null && c.raw().equals(raw)) return c.value();
        Remote r = parseRemote(raw);
        remote.put(id, new Cached(raw, r));
        return r;
    }

    private static float[] fields(String raw, String id) {
        for (String part : raw.split(";")) {
            if (!part.startsWith(id + "=")) continue;
            String[] f = part.substring(id.length() + 1).split(",");
            if (f.length < 5 || !f[0].equals("1")) return null;
            try {
                float[] r = new float[4];
                for (int i = 0; i < 4; i++) r[i] = Float.parseFloat(f[i + 1]);
                return r;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static float clamp(float v, float lo, float hi) {
        return Float.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v));
    }

    private static Remote parseRemote(String raw) {
        float[] a = fields(raw, "breasts");
        if (a == null) return null;
        float sz = clamp(a[0] - 1f, 0f, 1.5f);
        if (sz < 0.01f) return null;
        float cl = clamp(a[1] / 10f, 0f, 0.3f);
        boolean jk = a[2] >= 0.5f;
        float[] b = fields(raw, "breasts_b");
        float[] c = fields(raw, "breasts_c");
        return new Remote(sz, cl, jk,
                b == null ? 1f : clamp(b[0], 0.5f, 3f),
                b == null ? 1f : clamp(b[1], 0.5f, 2f),
                b == null ? 1f : clamp(b[2], 0.5f, 2f),
                b == null ? 1f : clamp(b[3], 0.5f, 3f),
                c == null ? 0f : clamp(c[1], -20f, 20f),
                c == null ? 0f : clamp(c[2], 0f, 1f));
    }

    /** Считает физику и собирает снимок для кадра. null = груди нет (модуль выключен, чужой игрок, нагрудник...). */
    public BreastRenderData snapshot(AbstractClientPlayerEntity p, PlayerEntityRenderState state, float tickDelta) {
        if (!isEnabled()) return null;
        applyPreset();
        MinecraftClient mc = MinecraftClient.getInstance();
        float sz = size.value;
        float cl = cleavage.value;
        boolean jk = jacket.value;
        float ox = offX.value;
        float oy = offY.value;
        float oz = offZ.value;
        float scl = scale.value, wd = width.value, ht = height.value, dp = depth.value, tl = tilt.value, sg = sag.value;
        if (p != mc.player) {
            if (!showOthers.value) return null;
            Remote r = remoteOf(p.getUuid());
            if (r == null) return null;
            sz = r.size();
            cl = r.cleavage();
            jk = r.jacket();
            scl = r.scale();
            wd = r.width();
            ht = r.height();
            dp = r.depth();
            tl = r.tilt();
            sg = r.sag();
            ox = 0f;
            oy = 0f;
            oz = 0f;
        }
        if (sz <= 0f) return null;

        BreastPhysics ph = states.computeIfAbsent(p.getId(), k -> new BreastPhysics());
        if (ph.lastAge != p.age) {
            ph.lastAge = p.age;
            ph.update(p, sz, bounce.value, floppiness.value, physics.value);
        }

        ItemStack chest = state.equippedChestStack;
        boolean armored = chest != null && !chest.isEmpty() && !chest.isOf(Items.ELYTRA);
        if (armored && !showInArmor.value) return null;

        BreastRenderData d = new BreastRenderData();
        d.size = ph.size(tickDelta);
        d.posX = ph.posX(tickDelta) * swayX.value;
        d.posY = ph.posY(tickDelta) * bounceY.value;
        d.rot = ph.rot(tickDelta) * swayRot.value;
        d.scale = scl;
        d.width = wd;
        d.height = ht;
        d.depth = dp;
        d.tilt = tl;
        d.sag = sg;
        d.breathAmp = breathAmp.value;
        d.clip = clip.value;
        d.cleavage = cl;
        d.offX = ox;
        d.offY = oy;
        d.offZ = oz;
        d.physics = physics.value;
        d.jacket = jk;
        d.armored = armored;
        d.breathing = breathing.value && (!p.isSubmergedInWater() || p.hasStatusEffect(StatusEffects.WATER_BREATHING));
        d.ageInTicks = state.age;
        return d;
    }

    @Override
    public void tick(MinecraftClient mc) {
        applyPreset();
        if (mc.world != lastWorld) {
            states.clear();
            remote.clear();
            lastWorld = mc.world;
        }
        if (++cleanTimer >= 200) {
            cleanTimer = 0;
            if (mc.world != null) states.keySet().removeIf(id -> mc.world.getEntityById(id) == null);
            if (mc.world != null) remote.keySet().removeIf(id -> mc.world.getPlayerByUuid(id) == null);
        }
    }

    @Override
    public void onDisable() {
        states.clear();
        remote.clear();
    }
}
