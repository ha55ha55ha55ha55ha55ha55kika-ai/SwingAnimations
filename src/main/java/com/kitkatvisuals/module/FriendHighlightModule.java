package com.kitkatvisuals.module;

import com.kitkatvisuals.KitKatVisualsClient;
import com.kitkatvisuals.link.FriendLink;
import com.kitkatvisuals.render.Batch;
import com.kitkatvisuals.render.FriendStateAccess;
import com.kitkatvisuals.render.Projection;
import com.kitkatvisuals.render.Trig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.model.Model;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.state.BipedEntityRenderState;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.DyedColorComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Подсветка друзей: в толпе сразу видно, где свои. Друг это игрок из списка друзей мода (FriendLink, по UUID).
 * Всё только на клиенте и только отрисовка. Ничто из этого не светит сквозь блоки: свечение и кольцо идут с тестом глубины,
 * метка над головой скрывается, если между камерой и игроком есть блок (другие игроки метку не закрывают).
 * Пять независимых режимов, у каждого свой переключатель и свой цвет:
 * 1) Кожаная броня: броня друга рисуется как кожаная, окрашенная выбранным цветом (подмена предметов в render state на время ArmorFeatureRenderer.render);
 * 2) Свечение: несколько увеличенных полупрозрачных копий модели тела выбранного цвета (слой Eyes, без записи глубины);
 * 3) Ник зелёным (цвет настраивается) над головой и отдельно в списке игроков (TAB);
 * 4) Метка над головой: ромб с дистанцией, виден только при прямой видимости;
 * 5) Кольцо под ногами: пульсирующее кольцо на земле.
 */
public final class FriendHighlightModule extends Module {
    private static final String[] PRESETS = {"Green", "Red", "Blue", "Cyan", "Yellow", "Orange", "Pink", "White", "Custom"};
    private static final int[] PRESET_RGB = {0x55FF55, 0xFF5555, 0x5599FF, 0x55FFFF, 0xFFFF55, 0xFFAA00, 0xFF55FF, 0xFFFFFF};
    private static final int FULL_LIGHT = 15728880;
    /** Сплошной белый квадрат: цвет слоя получается чистым, без рисунка скина. */
    private static final Identifier WHITE = Identifier.of("kitkatvisuals", "textures/misc/white.png");
    private static final int GLOW_LAYERS = 3;
    /** Центр модели тела по вертикали (в единицах блока, в системе координат модели): от макушки -0.5 до ступней +1.5. */
    private static final float MODEL_CENTER_Y = 0.5f;

    private static FriendHighlightModule instance;

    /** Выбор цвета: пресет или свой RGB. */
    private static final class Pick {
        final Setting.Mode mode;
        final Setting.Num r;
        final Setting.Num g;
        final Setting.Num b;

        Pick(Module m, String key, String label, int preset) {
            mode = m.add(new Setting.Mode(key + "_color", label, PRESETS));
            mode.index = preset;
            r = m.add(new Setting.Num(key + "_r", label + ": Red", 85f, 0f, 255f, 1f).<Setting.Num>visibleWhen(this::custom));
            g = m.add(new Setting.Num(key + "_g", label + ": Green", 255f, 0f, 255f, 1f).<Setting.Num>visibleWhen(this::custom));
            b = m.add(new Setting.Num(key + "_b", label + ": Blue", 85f, 0f, 255f, 1f).<Setting.Num>visibleWhen(this::custom));
        }

        boolean custom() { return mode.is("Custom"); }

        /** RGB без альфы. */
        int rgb() {
            if (custom()) return ((int) r.value << 16) | ((int) g.value << 8) | (int) b.value;
            return PRESET_RGB[Math.min(mode.index, PRESET_RGB.length - 1)];
        }
    }

    private final Setting.Num range = add(new Setting.Num("range", "Range (blocks)", 64f, 8f, 128f, 4f));

    private final Setting.Bool armor = add(new Setting.Bool("armor", "Leather armor", true));
    private final Pick armorPick = new Pick(this, "armor", "Armor", 0);

    private final Setting.Bool glow = add(new Setting.Bool("glow", "Glow", true));
    private final Pick glowPick = new Pick(this, "glow", "Glow", 0);
    private final Setting.Num glowSize = add(new Setting.Num("glow_size", "Glow size", 0.04f, 0.02f, 0.12f, 0.01f));
    private final Setting.Num glowPower = add(new Setting.Num("glow_power", "Glow intensity", 0.8f, 0.2f, 1.5f, 0.05f));

    private final Setting.Bool nick = add(new Setting.Bool("nick", "Nickname color", true));
    private final Setting.Bool tabNick = add(new Setting.Bool("tab", "Nickname color in TAB", true));
    private final Pick nickPick = new Pick(this, "nick", "Nickname", 0);

    private final Setting.Bool marker = add(new Setting.Bool("marker", "Marker above head (line of sight only)", true));
    private final Setting.Bool markerDist = add(new Setting.Bool("marker_distance", "Marker: distance", true));
    private final Setting.Bool ring = add(new Setting.Bool("ring", "Ring under feet", true));
    private final Pick markPick = new Pick(this, "mark", "Marker and ring", 0);

    private final float[] scr = new float[4];

    // Состояние окон отрисовки. Рендер идёт в одном потоке, поэтому достаточно статических полей.
    private static boolean glowOn;
    private static boolean glowDrawing;
    private static boolean glowBroken;
    private static Object glowBody;
    private static VertexConsumerProvider glowProvider;

    private static final ItemStack[] SAVED = new ItemStack[4];
    private static boolean armorSwapped;
    private static final Item[] LEATHER_ITEMS = {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS};
    private static final String[] ARMOR_SUFFIX = {"_helmet", "_chestplate", "_leggings", "_boots"};
    private static final ItemStack[] LEATHER = new ItemStack[4];
    private static int leatherRgb = -1;

    private static List<FriendLink.Friend> idsSource;
    private static Set<UUID> ids = Set.of();

    public FriendHighlightModule() {
        super("friend_highlight", "Подсветка друзей", "render");
        instance = this;
        this.enabled = true;        // включён по умолчанию (сохранённый конфиг это перекроет)
    }

    @Override
    public void onEnable() {
        glowBroken = false;
    }

    @Override
    public boolean wantsWorldRender() {
        return isEnabled();         // нужно и для кольца, и чтобы Projection получал матрицы камеры (метка)
    }

    // ---------------------------------------------------------------- кто друг

    /** Друг ли игрок с этим UUID (список друзей мода, FriendLink). */
    public static boolean isFriendId(UUID id) {
        if (id == null) return false;
        List<FriendLink.Friend> src = FriendLink.friends();
        if (src != idsSource) {
            Set<UUID> s = new HashSet<>();
            for (FriendLink.Friend f : src) s.add(f.id());
            ids = s;
            idsSource = src;
        }
        return ids.contains(id);
    }

    /** Нужна ли подсветка для этой сущности: модуль включён, это чужой игрок-друг и он в радиусе. */
    public static boolean isTarget(LivingEntity e) {
        FriendHighlightModule m = instance;
        if (m == null || !m.isEnabled() || !(e instanceof PlayerEntity p)) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || p == mc.player) return false;
        double r = m.range.value;
        if (mc.player.squaredDistanceTo(p) > r * r) return false;
        return isFriendId(p.getUuid());
    }

    // ---------------------------------------------------------------- 3) ник

    /** Перекрашивает ник друга. tab = true: для списка игроков (TAB). Не друг или режим выключен: возвращает исходный текст. */
    public static Text nick(Text original, UUID id, boolean tab) {
        FriendHighlightModule m = instance;
        if (m == null || original == null || !m.isEnabled()) return original;
        if (!(tab ? m.tabNick.value : m.nick.value)) return original;
        if (!isFriendId(id)) return original;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && id.equals(mc.player.getUuid())) return original;
        return Text.literal(original.getString()).setStyle(Style.EMPTY.withColor(m.nickPick.rgb()));
    }

    // ---------------------------------------------------------------- 1) кожаная броня

    public static void armorBegin(BipedEntityRenderState s) {
        armorSwapped = false;
        FriendHighlightModule m = instance;
        if (m == null || !m.isEnabled() || !m.armor.value || s == null) return;
        if (!(s instanceof FriendStateAccess f) || !f.kitkat$isFriend()) return;
        refreshLeather(m.armorPick.rgb());
        SAVED[0] = s.equippedHeadStack;
        SAVED[1] = s.equippedChestStack;
        SAVED[2] = s.equippedLegsStack;
        SAVED[3] = s.equippedFeetStack;
        s.equippedHeadStack = leatherFor(SAVED[0], 0);
        s.equippedChestStack = leatherFor(SAVED[1], 1);
        s.equippedLegsStack = leatherFor(SAVED[2], 2);
        s.equippedFeetStack = leatherFor(SAVED[3], 3);
        armorSwapped = true;
    }

    public static void armorEnd(BipedEntityRenderState s) {
        if (!armorSwapped || s == null) return;
        armorSwapped = false;
        s.equippedHeadStack = SAVED[0];
        s.equippedChestStack = SAVED[1];
        s.equippedLegsStack = SAVED[2];
        s.equippedFeetStack = SAVED[3];
        for (int i = 0; i < SAVED.length; i++) SAVED[i] = null;
    }

    private static void refreshLeather(int rgb) {
        if (rgb == leatherRgb && LEATHER[0] != null) return;
        for (int i = 0; i < LEATHER.length; i++) {
            ItemStack st = new ItemStack(LEATHER_ITEMS[i]);
            st.set(DataComponentTypes.DYED_COLOR, new DyedColorComponent(rgb, false));
            LEATHER[i] = st;
        }
        leatherRgb = rgb;
    }

    /** Кожаная замена для предмета брони в этом слоте. Пустой слот, элитры и всё, что не броня этого слота, остаётся как есть. */
    private static ItemStack leatherFor(ItemStack original, int slot) {
        if (original == null || original.isEmpty() || original.isOf(Items.ELYTRA)) return original;
        String path = Registries.ITEM.getId(original.getItem()).getPath();
        return path.endsWith(ARMOR_SUFFIX[slot]) ? LEATHER[slot] : original;
    }

    // ---------------------------------------------------------------- 2) свечение

    public static void glowBegin(LivingEntityRenderState state, Object body, VertexConsumerProvider provider) {
        glowOn = false;
        glowBody = null;
        glowProvider = null;
        FriendHighlightModule m = instance;
        if (m == null || !m.isEnabled() || !m.glow.value || glowBroken) return;
        if (!(state instanceof FriendStateAccess f) || !f.kitkat$isFriend()) return;
        glowBody = body;
        glowProvider = provider;
        glowOn = true;
    }

    public static void glowEnd() {
        glowOn = false;
        glowBody = null;
        glowProvider = null;
    }

    /** Вызывается после каждого Model.render. Рисует свечение только после модели тела друга. */
    public static void glowAfterBody(Model model, MatrixStack ms) {
        if (!glowOn || glowDrawing || model != glowBody) return;
        FriendHighlightModule m = instance;
        if (m == null) return;
        glowDrawing = true;
        try {
            m.drawGlow(model, ms);
        } catch (Throwable t) {
            glowBroken = true;      // ошибка гасит только свечение, остальные режимы работают
            KitKatVisualsClient.LOGGER.warn("FriendHighlight: свечение отключено из-за ошибки: {}", t.toString());
        } finally {
            glowDrawing = false;
        }
    }

    private void drawGlow(Model body, MatrixStack ms) {
        long now = System.currentTimeMillis();
        float t = now / 1000f * 1.6f;
        float pulse = 0.85f + 0.15f * (float) Math.sin(t * 2.4f);
        VertexConsumer vc = glowProvider.getBuffer(RenderLayer.getEyes(WHITE));
        int rgb = glowPick.rgb();
        for (int k = 1; k <= GLOW_LAYERS; k++) {
            float s = 1f + glowSize.value * k * 0.6f;
            float a = Math.min(1f, glowPower.value * pulse * 0.28f / (1f + (k - 1) * 0.8f));
            ms.push();
            ms.translate(0f, MODEL_CENTER_Y, 0f);
            ms.scale(s, s, s);
            ms.translate(0f, -MODEL_CENTER_Y, 0f);
            body.render(ms, vc, FULL_LIGHT, OverlayTexture.DEFAULT_UV, Batch.argb(rgb, a));
            ms.pop();
        }
    }

    // ---------------------------------------------------------------- 5) кольцо под ногами

    @Override
    public void render(RenderContext c) {
        if (!ring.value) return;
        MinecraftClient mc = c.mc;
        if (mc.world == null || mc.player == null) return;
        double r2 = (double) range.value * range.value;
        int rgb = markPick.rgb();
        final int seg = 32;
        double[] cs = Trig.cos(seg);
        double[] sn = Trig.sin(seg);
        Batch strip = null;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof PlayerEntity p) || p == mc.player || p.isRemoved() || p.isSpectator()) continue;
            if (mc.player.squaredDistanceTo(p) > r2 || !isFriendId(p.getUuid())) continue;
            if (strip == null) {
                Batch.begin(true, true);        // тест глубины включён: сквозь блоки кольцо не видно
                strip = Batch.strip();
            }
            double x = MathHelper.lerp(c.tickDelta, p.lastRenderX, p.getX());
            double y = MathHelper.lerp(c.tickDelta, p.lastRenderY, p.getY()) + 0.02;
            double z = MathHelper.lerp(c.tickDelta, p.lastRenderZ, p.getZ());
            float pulse = 0.65f + 0.35f * (float) Math.sin(c.now / 350.0 + p.getId());
            double rIn = 0.55;
            double rOut = 0.75;
            strip.restart();
            for (int i = 0; i <= seg; i++) {
                strip.v(c.m, x + cs[i] * rIn, y, z + sn[i] * rIn, Batch.argb(rgb, 0f));
                strip.v(c.m, x + cs[i] * rOut, y, z + sn[i] * rOut, Batch.argb(rgb, 0.55f * pulse));
            }
            strip.restart();
            for (int i = 0; i <= seg; i++) {
                strip.v(c.m, x + cs[i] * rOut, y, z + sn[i] * rOut, Batch.argb(rgb, 0.9f * pulse));
                strip.v(c.m, x + cs[i] * (rOut + 0.04), y, z + sn[i] * (rOut + 0.04), Batch.argb(rgb, 0.45f * pulse));
            }
        }
        if (strip != null) {
            strip.flush();
            Batch.end();
        }
    }

    // ---------------------------------------------------------------- 4) метка над головой

    @Override
    public void renderHud(DrawContext ctx, float tickDelta) {
        if (!marker.value) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || mc.options.hudHidden || !Projection.valid()) return;
        Vec3d cam = Projection.camPos();
        TextRenderer tr = mc.textRenderer;
        int w = ctx.getScaledWindowWidth();
        int h = ctx.getScaledWindowHeight();
        double r2 = (double) range.value * range.value;
        int rgb = 0xFF000000 | markPick.rgb();
        int bob = Math.round(2f * (float) Math.sin(System.currentTimeMillis() / 250.0));
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof PlayerEntity p) || p == mc.player || p.isRemoved() || p.isSpectator()) continue;
            if (mc.player.squaredDistanceTo(p) > r2 || !isFriendId(p.getUuid())) continue;
            double x = MathHelper.lerp(tickDelta, p.lastRenderX, p.getX());
            double y = MathHelper.lerp(tickDelta, p.lastRenderY, p.getY());
            double z = MathHelper.lerp(tickDelta, p.lastRenderZ, p.getZ());
            double ph = p.getHeight();
            // виден ли игрок: хотя бы голова или середина тела без блока на пути (другие игроки не мешают)
            if (!clear(mc, cam, new Vec3d(x, y + ph * 0.92, z)) && !clear(mc, cam, new Vec3d(x, y + ph * 0.5, z))) continue;
            if (!Projection.project(x, y + ph + 0.55, z, scr, w, h)) continue;
            int sx = Math.round(scr[0]);
            int sy = Math.round(scr[1]) + bob;
            diamond(ctx, sx, sy, rgb, 5);
            if (markerDist.value) {
                String d = Math.round(Projection.distance(x, y, z)) + " m";
                ctx.drawCenteredTextWithShadow(tr, Text.literal(d), sx, sy - 16, rgb);
            }
        }
    }

    /** Нет ли блока между камерой и точкой (по коллайдеру: стекло тоже считается преградой). */
    private static boolean clear(MinecraftClient mc, Vec3d from, Vec3d to) {
        BlockHitResult r = mc.world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, mc.player));
        return r.getType() == HitResult.Type.MISS;
    }

    private static void diamond(DrawContext ctx, int cx, int cy, int rgb, int r) {
        for (int dy = -r - 1; dy <= r + 1; dy++) {                // тёмная обводка
            int half = r + 1 - Math.abs(dy);
            ctx.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, 0xFF000000);
        }
        for (int dy = -r; dy <= r; dy++) {                        // заливка
            int half = r - Math.abs(dy);
            ctx.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, rgb);
        }
        ctx.fill(cx - 1, cy - 1, cx + 2, cy + 2, 0xFFFFFFFF);     // белая точка в центре
    }
}
