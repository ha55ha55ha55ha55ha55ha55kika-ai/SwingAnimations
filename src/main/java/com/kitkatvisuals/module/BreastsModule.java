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
    private final Setting.Num size = add(new Setting.Num("size", "Bust size", 0.6f, 0f, 0.8f, 0.01f));
    private final Setting.Num cleavage = add(new Setting.Num("cleavage", "Cleavage", 0f, 0f, 0.1f, 0.005f));
    private final Setting.Bool physics = add(new Setting.Bool("physics", "Physics", true));
    private final Setting.Num bounce = add(new Setting.Num("bounce", "Bounce", 0.333f, 0f, 0.5f, 0.01f));
    private final Setting.Num floppiness = add(new Setting.Num("floppiness", "Floppiness", 0.75f, 0.25f, 1f, 0.01f));
    private final Setting.Num offX = add(new Setting.Num("off_x", "Offset X", 0f, -1f, 1f, 0.1f));
    private final Setting.Num offY = add(new Setting.Num("off_y", "Offset Y", 0f, -1f, 1f, 0.1f));
    private final Setting.Num offZ = add(new Setting.Num("off_z", "Offset Z", 0f, -1f, 0f, 0.1f));
    private final Setting.Bool jacket = add(new Setting.Bool("jacket", "Clothing layer", true));
    private final Setting.Bool breathing = add(new Setting.Bool("breathing", "Breathing", true));
    private final Setting.Bool share = add(new Setting.Bool("share", "Share with other Visual users", true));
    private final Setting.Bool showOthers = add(new Setting.Bool("show_others", "Show on other Visual users", true));
    private final Setting.Bool showInArmor = add(new Setting.Bool("show_in_armor", "Show over chestplate", false));

    private final Map<Integer, BreastPhysics> states = new HashMap<>();
    private final Map<UUID, Cached> remote = new HashMap<>();

    private record Remote(float size, float cleavage, boolean jacket) {}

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
     * Запись для строки косметики (её передаёт реле): размер груди хранится как «1 + размер», вырез как «вырез x 10»,
     * слой одежды как 0 или 1. Пустая строка: не отправляем (модуль выключен, отправка отключена или размер 0).
     */
    public String shareItem() {
        if (!isEnabled() || !share.value || size.value <= 0f) return "";
        return String.format(Locale.ROOT, "breasts=1,%.3f,%.2f,%d,0", 1f + size.value, cleavage.value * 10f, jacket.value ? 1 : 0);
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

    private static Remote parseRemote(String raw) {
        for (String part : raw.split(";")) {
            if (!part.startsWith("breasts=")) continue;
            String[] f = part.substring(8).split(",");
            if (f.length < 5 || !f[0].equals("1")) return null;
            try {
                float sz = Math.max(0f, Math.min(0.8f, Float.parseFloat(f[1]) - 1f));
                float cl = Math.max(0f, Math.min(0.1f, Float.parseFloat(f[2]) / 10f));
                boolean jk = Float.parseFloat(f[3]) >= 0.5f;
                return sz < 0.01f ? null : new Remote(sz, cl, jk);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    /** Считает физику и собирает снимок для кадра. null = груди нет (модуль выключен, чужой игрок, нагрудник...). */
    public BreastRenderData snapshot(AbstractClientPlayerEntity p, PlayerEntityRenderState state, float tickDelta) {
        if (!isEnabled()) return null;
        MinecraftClient mc = MinecraftClient.getInstance();
        float sz = size.value;
        float cl = cleavage.value;
        boolean jk = jacket.value;
        float ox = offX.value;
        float oy = offY.value;
        float oz = offZ.value;
        if (p != mc.player) {
            if (!showOthers.value) return null;
            Remote r = remoteOf(p.getUuid());
            if (r == null) return null;
            sz = r.size();
            cl = r.cleavage();
            jk = r.jacket();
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
        d.posX = ph.posX(tickDelta);
        d.posY = ph.posY(tickDelta);
        d.rot = ph.rot(tickDelta);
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
