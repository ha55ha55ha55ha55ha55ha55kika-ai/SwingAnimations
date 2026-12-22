package com.kitkatvisuals.gui;

import com.kitkatvisuals.KitKatVisualsClient;
import com.kitkatvisuals.cosmetics.CosmeticMesh;
import com.kitkatvisuals.cosmetics.CosmeticModel;
import com.kitkatvisuals.cosmetics.CosmeticState;
import com.kitkatvisuals.cosmetics.SkinMesh;
import com.kitkatvisuals.fun.Titles;
import com.kitkatvisuals.module.CosmeticsModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Гардероб: слева 3D-превью скина вместе с надетой косметикой (перетаскивание крутит, колёсико приближает),
 * справа список предметов и ползунки размера и положения выбранного предмета.
 */
public final class WardrobeScreen extends Screen {
    private static final int ROW_H = 18;
    private static final int BTN_H = 18;
    private static final int GAP = 3;
    private static final int FULL_LIGHT = 0xF000F0;
    private static final Identifier STEVE_SKIN = Identifier.of("minecraft", "textures/entity/player/wide/steve.png");

    private static final String[] SLIDER_LABELS = {"Размер", "Смещение X (вправо)", "Смещение Y (вверх)", "Смещение Z (назад)"};
    private static final float[] SLIDER_MIN = {CosmeticState.SCALE_MIN, CosmeticState.POS_MIN, CosmeticState.POS_MIN, CosmeticState.POS_MIN};
    private static final float[] SLIDER_MAX = {CosmeticState.SCALE_MAX, CosmeticState.POS_MAX, CosmeticState.POS_MAX, CosmeticState.POS_MAX};

    private final Screen parent;
    private final CosmeticsModule module;
    private final List<CosmeticModel> items = new ArrayList<>();

    private float yaw = 160f, pitch = 8f, zoom = 1f;
    private boolean dragPreview;
    private int dragSlider = -1;
    private int sel;
    /** Открыта вкладка «Титулы» (иначе обычные предметы). */
    private boolean titlesTab;

    private int vx, vy, vw, vh;
    private int px, py, pw, ph;
    private int listY, slidersY, sliderStep, btnY, btnW;
    /** Сетка карточек: число колонок, размеры карточки. */
    private int cols = 2, tileW = 60, tileH = 64;
    /** Последняя ошибка 3D-рендера (показывается на экране) и число квадов в основной сцене. */
    private String sceneError;
    private int lastQuads;

    public WardrobeScreen(Screen parent, CosmeticsModule module) {
        super(Text.literal("Wardrobe"));
        this.parent = parent;
        this.module = module;
        items.addAll(CosmeticModel.all());
    }

    @Override
    protected void init() {
        vx = 8;
        vy = 8;
        vw = Math.max(120, (int) (width * 0.5f) - 8);
        vh = height - 16;
        px = vx + vw + 8;
        py = 8;
        pw = Math.max(120, width - px - 8);
        ph = height - 16;
        listY = py + 26;
        btnY = py + ph - 10 - BTN_H;
        btnW = (pw - 24 - GAP) / 2;
        cols = Math.max(2, Math.min(4, (pw - 24 + GAP) / 70));
        tileW = (pw - 24 - (cols - 1) * GAP) / cols;
        int rows = Math.max(1, (items.size() + cols - 1) / cols);
        int freeForTiles = (btnY - 6) - listY - 4 * 16 - 10;   // под ползунки оставляем минимум 4 строки
        tileH = MathHelper.clamp(freeForTiles / rows - GAP, 44, 72);
        slidersY = listY + rows * (tileH + GAP) + 6;
        int avail = btnY - 6 - slidersY;
        sliderStep = Math.max(16, Math.min(26, avail / 4));
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public void close() {
        module.save();
        if (client != null) client.setScreen(parent);
    }

    private CosmeticModel current() { return items.isEmpty() ? null : items.get(MathHelper.clamp(sel, 0, items.size() - 1)); }

    // ---------------- значения ползунков ----------------

    private float get(CosmeticState s, int i) {
        return switch (i) {
            case 0 -> s.scale;
            case 1 -> s.ox;
            case 2 -> s.oy;
            default -> s.oz;
        };
    }

    private void set(CosmeticState s, int i, float v) {
        switch (i) {
            case 0 -> s.scale = v;
            case 1 -> s.ox = v;
            case 2 -> s.oy = v;
            default -> s.oz = v;
        }
    }

    private String format(CosmeticState s, int i) {
        return i == 0 ? Math.round(s.scale * 100f) + "%" : String.format(java.util.Locale.ROOT, "%.1f", get(s, i));
    }

    // ---------------- отрисовка ----------------

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        renderBackground(ctx, mx, my, delta);

        // превью
        Ui.rect(ctx, vx, vy, vw, vh, 8, Ui.BG);
        Ui.outline(ctx, vx, vy, vw, vh, 8, Ui.OUTLINE);
        Hud.text(ctx, "Тяните, чтобы вращать. Колёсико: масштаб", vx + 8, vy + vh - 14, Ui.TEXT_DIM);
        Hud.text(ctx, "Нажмите карточку справа: надеть или снять", vx + 8, vy + vh - 26, Ui.TEXT_DIM);
        drawPreview(ctx);

        // правая панель
        Ui.rect(ctx, px, py, pw, ph, 8, Ui.BG);
        Ui.outline(ctx, px, py, pw, ph, 8, Ui.OUTLINE);
        Hud.text(ctx, "Гардероб", px + 12, py + 9, Ui.TEXT);

        drawTabs(ctx, mx, my);
        if (titlesTab) {
            drawTitles(ctx, mx, my);
        } else {
            for (int i = 0; i < items.size(); i++) {
                CosmeticModel m = items.get(i);
                CosmeticState st = module.state(m);
                int tx = tileX(i), ty = tileY(i);
                boolean hov = mx >= tx && mx < tx + tileW && my >= ty && my < ty + tileH;
                Ui.rect(ctx, tx, ty, tileW, tileH, 5, hov ? Ui.FIELD_HOVER : Ui.FIELD);
                Ui.outline(ctx, tx, ty, tileW, tileH, 5, i == sel ? Ui.ACCENT_LINE : (st.equipped ? Ui.ACCENT : Ui.OUTLINE));
                drawTile(ctx, m, tx + 2, ty + 2, tileW - 4, tileH - 16);
                if (st.equipped) {   // отметка «надето»
                    Ui.rect(ctx, tx + tileW - 12, ty + 3, 9, 9, 2, Ui.ACCENT);
                    ctx.fill(tx + tileW - 10, ty + 5, tx + tileW - 5, ty + 10, 0xFF101010);
                }
                Hud.text(ctx, fit(m.title(), tileW - 8), tx + 4, ty + tileH - 12, st.equipped ? Ui.TEXT : Ui.TEXT_DIM);
            }

            if (items.isEmpty()) {
                Hud.text(ctx, fit("Модели не загрузились: нет assets/kitkatvisuals/cosmetics", pw - 24), px + 12, listY, 0xFFFF6B6B);
            }
            CosmeticModel cur = current();
            if (cur != null) {
                CosmeticState s = module.state(cur);
                for (int i = 0; i < 4; i++) {
                    int sy = slidersY + i * sliderStep;
                    Hud.text(ctx, SLIDER_LABELS[i], px + 12, sy, Ui.TEXT_DIM);
                    Hud.textRight(ctx, format(s, i), px + pw - 12, sy, Ui.TEXT);
                    int bx = px + 12, bw = pw - 24, by = sy + 11;
                    Ui.rect(ctx, bx, by, bw, 6, 3, Ui.FIELD);
                    float t = (get(s, i) - SLIDER_MIN[i]) / (SLIDER_MAX[i] - SLIDER_MIN[i]);
                    int fw = Math.round(bw * MathHelper.clamp(t, 0f, 1f));
                    if (fw > 0) Ui.rect(ctx, bx, by, Math.max(6, fw), 6, 3, Ui.ACCENT);
                }
            }


        }

        button(ctx, mx, my, px + 12, btnY, titlesTab ? "Снять" : "Сброс");
        button(ctx, mx, my, px + 12 + btnW + GAP, btnY, "Готово");
    }

    private static final String[] TAB_LABELS = {"Предметы", "Титулы"};

    private int tabW(int i) { return Hud.w(TAB_LABELS[i]) + 12; }

    private int tabX(int i) {
        int x1 = px + pw - 12 - tabW(1);
        return i == 1 ? x1 : x1 - 3 - tabW(0);
    }

    private void drawTabs(DrawContext ctx, int mx, int my) {
        for (int i = 0; i < 2; i++) {
            int x = tabX(i), y = py + 5, w = tabW(i), h = 14;
            boolean sel = (i == 1) == titlesTab;
            boolean hov = mx >= x && mx < x + w && my >= y && my < y + h;
            Ui.rect(ctx, x, y, w, h, 5, sel ? Ui.FIELD_HOVER : (hov ? Ui.FIELD_HOVER : Ui.FIELD));
            Ui.outline(ctx, x, y, w, h, 5, sel ? Ui.ACCENT_LINE : Ui.OUTLINE);
            Hud.text(ctx, TAB_LABELS[i], x + 6, y + 3, sel ? Ui.TEXT : Ui.TEXT_DIM);
        }
    }

    private void drawTitles(DrawContext ctx, int mx, int my) {
        Titles.Def eq = Titles.current();
        for (int i = 0; i < Titles.ALL.size(); i++) {
            Titles.Def d = Titles.ALL.get(i);
            boolean own = Titles.owns(d.id());
            boolean on = eq != null && eq.id().equals(d.id());
            int ry = listY + i * (ROW_H + 2);
            boolean hov = own && mx >= px + 12 && mx < px + pw - 12 && my >= ry && my < ry + ROW_H;
            Ui.rect(ctx, px + 12, ry, pw - 24, ROW_H, 5, hov ? Ui.FIELD_HOVER : Ui.FIELD);
            Ui.outline(ctx, px + 12, ry, pw - 24, ROW_H, 5, on ? Ui.ACCENT_LINE : Ui.OUTLINE);
            int bx = px + 19, by = ry + (ROW_H - 10) / 2;
            Ui.outline(ctx, bx, by, 10, 10, 2, on ? Ui.ACCENT : Ui.OUTLINE);
            if (on) ctx.fill(bx + 3, by + 3, bx + 7, by + 7, Ui.ACCENT);
            if (own) {
                Hud.text(ctx, d.text(), px + 36, ry + (ROW_H - 8) / 2, 0xFFFFFFFF);
            } else {
                Hud.text(ctx, "???", px + 36, ry + (ROW_H - 8) / 2, Ui.TEXT_DIM);
                Hud.textRight(ctx, "не выбит", px + pw - 18, ry + (ROW_H - 8) / 2, Ui.TEXT_DIM);
            }
        }
        int hy = listY + Titles.ALL.size() * (ROW_H + 2) + 8;
        Hud.text(ctx, "Титул виден справа от ника только игрокам с модом.", px + 12, hy, Ui.TEXT_DIM);
        Hud.text(ctx, "Кейс открывается на HolyWorld (вкладка Fun).", px + 12, hy + 11, Ui.TEXT_DIM);
    }

    private void button(DrawContext ctx, int mx, int my, int x, int y, String label) {
        boolean hov = mx >= x && mx < x + btnW && my >= y && my < y + BTN_H;
        Ui.rect(ctx, x, y, btnW, BTN_H, 6, hov ? Ui.FIELD_HOVER : Ui.FIELD);
        Ui.outline(ctx, x, y, btnW, BTN_H, 6, hov ? Ui.ACCENT_LINE : Ui.OUTLINE);
        Hud.text(ctx, label, x + (btnW - Hud.w(label)) / 2, y + (BTN_H - 8) / 2, Ui.TEXT);
    }

    // ---------------- 3D ----------------

    private int tileX(int i) { return px + 12 + (i % cols) * (tileW + GAP); }

    private int tileY(int i) { return listY + (i / cols) * (tileH + GAP); }

    private static String fit(String t, int maxW) {
        if (Hud.w(t) <= maxW) return t;
        while (t.length() > 1 && Hud.w(t + "..") > maxW) t = t.substring(0, t.length() - 1);
        return t + "..";
    }

    /** Часть сцены: текстура, квады и параметры косметики (для тела: масштаб 1, смещение 0). */
    private record Part(Identifier tex, float[] q, float ax, float ay, float az, float sc, float ox, float oy, float oz) { }

    /** Главное превью: скин (или Стив вне мира) и вся надетая косметика. */
    private void drawPreview(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        var skin = mc.player != null ? mc.player.getSkinTextures() : null;
        Identifier skinTex = skin != null ? skin.texture() : STEVE_SKIN;
        boolean slim = skin != null && String.valueOf(skin.model()).equalsIgnoreCase("SLIM");
        float[] base = SkinMesh.base(slim);
        float[] outer = SkinMesh.overlay(slim);
        float[] body = new float[base.length + outer.length];
        System.arraycopy(base, 0, body, 0, base.length);
        System.arraycopy(outer, 0, body, base.length, outer.length);

        List<Part> parts = new ArrayList<>();
        parts.add(new Part(skinTex, body, 0f, 0f, 0f, 1f, 0f, 0f, 0f));
        float animT = (System.currentTimeMillis() % 3_600_000L) / 1000f;
        for (CosmeticModel cm : items) {
            CosmeticState st = module.state(cm);
            if (!st.equipped) continue;
            float[] q = cm.animated() ? cm.poseCopy(animT) : cm.quads;      // крылья в превью тоже машут
            parts.add(new Part(cm.texture, q, cm.ax, cm.ay, cm.az, st.scale, st.ox, st.oy, st.oz));
        }
        int quads = 0;
        for (Part p : parts) quads += p.q().length / 20;
        lastQuads = quads;
        float s = (vh - 28) / 40f * zoom;   // тело 32 пикселя, с крыльями выше
        drawScene(ctx, vx + 2, vy + 2, vw - 4, vh - 4, 6f, s, yaw, pitch, 8f, 16f, 8f, parts);

        // диагностика: если 3D не видно, здесь причина
        if (sceneError != null) {
            Hud.text(ctx, fit("3D ошибка: " + sceneError, vw - 16), vx + 8, vy + 8, 0xFFFF6B6B);
        } else {
            String d = "3D: " + lastQuads + " квадов";
            Hud.text(ctx, d, vx + vw - 8 - Hud.w(d), vy + 8, Ui.TEXT_DIM);
        }
    }

    /** Мини-превью карточки: одна косметика сама вращается; масштаб подгоняется под размер карточки. */
    private void drawTile(DrawContext ctx, CosmeticModel cm, int rx, int ry, int rw, int rh) {
        float[] r = cm.quads;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i + 2 < r.length; i += 5) {
            minX = Math.min(minX, r[i]);     maxX = Math.max(maxX, r[i]);
            minY = Math.min(minY, r[i + 1]); maxY = Math.max(maxY, r[i + 1]);
            minZ = Math.min(minZ, r[i + 2]); maxZ = Math.max(maxZ, r[i + 2]);
        }
        if (minX > maxX) return;
        float ext = Math.max(1f, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
        float s = Math.min(rw, rh) * 0.9f / ext;
        float ang = (System.currentTimeMillis() % 12_000L) / 12_000f * 360f;
        float animT = (System.currentTimeMillis() % 3_600_000L) / 1000f;
        float[] q = cm.animated() ? cm.poseCopy(animT) : cm.quads;
        List<Part> one = new ArrayList<>();
        one.add(new Part(cm.texture, q, 0f, 0f, 0f, 1f, 0f, 0f, 0f));
        drawScene(ctx, rx, ry, rw, rh, 0f, s, ang, 12f, (minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f, one);
    }

    /**
     * Рисует части в прямоугольнике (rx, ry, rw, rh) на слое GUI. s: пикселей экрана на единицу модели;
     * (cx, cy, cz): точка модели в центре прямоугольника. Части рисуются от дальней к ближней.
     * Любая ошибка попадает в sceneError (виден на экране), экран не ломается.
     */
    private void drawScene(DrawContext ctx, int rx, int ry, int rw, int rh, float yOff, float s,
                           float yawDeg, float pitchDeg, float cx, float cy, float cz, List<Part> parts) {
        MatrixStack ms = ctx.getMatrices();
        // Отсечение включается ДО преобразований модели: DrawContext.enableScissor пересчитывает прямоугольник текущей матрицей,
        // и после translate/scale/rotate он уезжает за экран, из-за чего вся 3D-сцена обрезается.
        ctx.draw(); // сначала дорисовать уже накопленные панели, иначе они лягут поверх модели
        ctx.enableScissor(rx, ry, rx + rw, ry + rh);
        ms.push();
        try {
            ms.translate(rx + rw / 2f, ry + rh / 2f + yOff, 150f);
            // вид спереди: вправо на экране = -X модели, вниз = -Y, к зрителю (больший z) = -Z модели
            ms.scale(-s, -s, -s);
            ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitchDeg));
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yawDeg));
            ms.translate(-cx, -cy, -cz);
            Matrix4f m = new Matrix4f(ms.peek().getPositionMatrix());
            {
                VertexConsumerProvider.Immediate vcp = MinecraftClient.getInstance().getBufferBuilders().getEntityVertexConsumers();
                List<Part> order = new ArrayList<>(parts);
                order.sort((a, b) -> Float.compare(
                        CosmeticMesh.center(m, a.q(), a.ax(), a.ay(), a.az(), a.sc(), a.ox(), a.oy(), a.oz())[2],
                        CosmeticMesh.center(m, b.q(), b.ax(), b.ay(), b.az(), b.sc(), b.ox(), b.oy(), b.oz())[2]));
                for (Part p : order) {
                    CosmeticMesh.emitGui(vcp.getBuffer(RenderLayer.getGuiTextured(p.tex())), m, p.q(),
                            p.ax(), p.ay(), p.az(), p.sc(), p.ox(), p.oy(), p.oz());
                    vcp.draw();
                }
                ctx.draw();
            }
            sceneError = null;
        } catch (Throwable t) {
            if (sceneError == null) KitKatVisualsClient.LOGGER.warn("Гардероб: ошибка 3D-рендера", t);
            sceneError = t.toString();
        } finally {
            ms.pop();
            ctx.disableScissor();
        }
    }

    // ---------------- ввод ----------------

    private int sliderAt(double mx, double my) {
        CosmeticModel cur = current();
        if (cur == null) return -1;
        for (int i = 0; i < 4; i++) {
            int sy = slidersY + i * sliderStep;
            if (mx >= px + 12 && mx < px + pw - 12 && my >= sy + 6 && my < sy + 20) return i;
        }
        return -1;
    }

    private void applySlider(int i, double mx) {
        CosmeticModel cur = current();
        if (cur == null || i < 0) return;
        float t = MathHelper.clamp((float) ((mx - (px + 12)) / (pw - 24)), 0f, 1f);
        float v = SLIDER_MIN[i] + (SLIDER_MAX[i] - SLIDER_MIN[i]) * t;
        if (i > 0) v = Math.round(v * 2f) / 2f; // шаг 0.5 пикселя
        set(module.state(cur), i, v);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        // вкладки «Предметы» / «Титулы»
        for (int i = 0; i < 2; i++) {
            if (mx >= tabX(i) && mx < tabX(i) + tabW(i) && my >= py + 5 && my < py + 19) {
                titlesTab = i == 1;
                return true;
            }
        }
        // кнопки
        if (my >= btnY && my < btnY + BTN_H) {
            if (mx >= px + 12 && mx < px + 12 + btnW) {
                if (titlesTab) {
                    Titles.Def eq = Titles.current();
                    if (eq != null) Titles.toggleEquip(eq.id());
                    return true;
                }
                CosmeticModel cur = current();
                if (cur != null) module.state(cur).reset(cur);
                module.save();
                return true;
            }
            if (mx >= px + 12 + btnW + GAP && mx < px + 12 + 2 * btnW + GAP) {
                close();
                return true;
            }
        }
        if (titlesTab) {
            for (int i = 0; i < Titles.ALL.size(); i++) {
                int ry = listY + i * (ROW_H + 2);
                if (mx >= px + 12 && mx < px + pw - 12 && my >= ry && my < ry + ROW_H) {
                    Titles.toggleEquip(Titles.ALL.get(i).id());
                    return true;
                }
            }
            if (mx >= vx && mx < vx + vw && my >= vy && my < vy + vh) dragPreview = true;
            return true;
        }
        // карточки: нажатие выбирает и надевает или снимает
        for (int i = 0; i < items.size(); i++) {
            int tx = tileX(i), ty = tileY(i);
            if (mx >= tx && mx < tx + tileW && my >= ty && my < ty + tileH) {
                sel = i;
                CosmeticState st = module.state(items.get(i));
                st.equipped = !st.equipped;
                module.save();
                return true;
            }
        }
        // ползунки
        int sl = sliderAt(mx, my);
        if (sl >= 0) {
            dragSlider = sl;
            applySlider(sl, mx);
            return true;
        }
        // превью
        if (mx >= vx && mx < vx + vw && my >= vy && my < vy + vh) {
            dragPreview = true;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragSlider >= 0) {
            applySlider(dragSlider, mx);
            return true;
        }
        if (dragPreview) {
            yaw += (float) dx * 1.2f;
            pitch = MathHelper.clamp(pitch + (float) dy * 0.8f, -60f, 60f);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragSlider >= 0) module.save();
        dragSlider = -1;
        dragPreview = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (mx >= vx && mx < vx + vw && my >= vy && my < vy + vh) {
            zoom = MathHelper.clamp(zoom + (float) vertical * 0.1f, 0.5f, 2.5f);
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }
}
