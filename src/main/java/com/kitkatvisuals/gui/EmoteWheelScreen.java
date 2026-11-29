package com.kitkatvisuals.gui;

import com.kitkatvisuals.emote.EmoteClip;
import com.kitkatvisuals.input.KeyBinds;
import com.kitkatvisuals.module.EmotesModule;
import com.kitkatvisuals.module.ModuleManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Колесо эмоций: круг из секторов, по одному на каждую эмоцию, в центре «Стоп».
 * Как пользоваться: нажать клавишу колеса и тапнуть/кликнуть сектор (работает на телефоне), либо (на ПК) зажать клавишу,
 * навести мышь на сектор и отпустить клавишу. Цифры 1-9 выбирают первые девять секторов, Esc закрывает.
 * Круг рисуется горизонтальными полосками по 2 px, заранее посчитанными при открытии, поэтому кадр дешёвый.
 */
public final class EmoteWheelScreen extends Screen {
    private static final double TAU = Math.PI * 2;
    private static final int C_RING = 0xB0141420;
    private static final int C_HOVER = 0xE09D6BFF;
    private static final int C_PLAY = 0xB02E9E5B;
    private static final int C_PLAY_HOVER = 0xE04CD98A;
    private static final int C_DISC = 0xC0101018;
    private static final int C_DISC_HOVER = 0xC03A3A48;
    private static final int C_STOP = 0xB05A1E24;
    private static final int C_STOP_HOVER = 0xE0E04C5A;
    private static final int STEP = 2;                    // высота полоски в пикселях

    private final String[] ids = EmoteClip.IDS;
    private final int n = ids.length;
    private final String[] names = new String[ids.length];
    private final List<int[]> cells = new ArrayList<>();  // {x1, y1, x2, y2, сектор}; сектор -2 = центральный круг
    private int cx, cy, rOut, rIn;
    private int mouseX, mouseY;
    private long openedAt;
    private boolean keyReleasedOnce;

    public EmoteWheelScreen() {
        super(Text.translatable("kitkatvisuals.emotes.title"));
    }

    @Override
    protected void init() {
        openedAt = System.currentTimeMillis();
        for (int i = 0; i < n; i++) names[i] = Text.translatable("kitkatvisuals.emote." + ids[i]).getString();
        int min = Math.min(width, height);
        rOut = Math.max(60, Math.min(135, (int) (min * 0.42)));
        rIn = (int) (rOut * 0.36);
        cx = width / 2;
        cy = height / 2 - 4;
        buildCells();
    }

    /** Разбивает кольцо и центральный круг на горизонтальные отрезки одного сектора (один раз при открытии). */
    private void buildCells() {
        cells.clear();
        double step = TAU / n;
        for (int y = cy - rOut; y < cy + rOut; y += STEP) {
            double dy = y + STEP / 2.0 - cy;
            int runStart = 0, runSector = Integer.MIN_VALUE;
            for (int x = cx - rOut; x <= cx + rOut + 1; x++) {
                int s = Integer.MIN_VALUE;                                  // MIN_VALUE = «здесь ничего»
                if (x <= cx + rOut) {
                    double dx = x + 0.5 - cx;
                    double r2 = dx * dx + dy * dy;
                    if (r2 <= (rIn - 3.0) * (rIn - 3.0)) {
                        s = -2;
                    } else if (r2 >= (double) rIn * rIn && r2 <= (double) rOut * rOut) {
                        double a = Math.atan2(dy, dx) + Math.PI / 2 + Math.PI / n;
                        a = ((a % TAU) + TAU) % TAU;
                        double frac = (a % step) / step;
                        double toEdge = Math.min(frac, 1 - frac) * step * Math.sqrt(r2);
                        if (toEdge >= 1.0) s = (int) (a / step) % n;        // у границы сектора оставляем зазор в 1 px
                    }
                }
                if (s != runSector) {
                    if (runSector != Integer.MIN_VALUE) cells.add(new int[]{runStart, y, x, y + STEP, runSector});
                    runStart = x;
                    runSector = s;
                }
            }
        }
    }

    /** -2 центр, -1 мимо, 0..n-1 сектор под точкой. */
    private int hoverAt(double mx, double my) {
        double dx = mx - cx, dy = my - cy;
        double r2 = dx * dx + dy * dy;
        if (r2 <= (double) rIn * rIn) return -2;
        if (r2 > (rOut + 8.0) * (rOut + 8.0)) return -1;
        double a = Math.atan2(dy, dx) + Math.PI / 2 + Math.PI / n;
        a = ((a % TAU) + TAU) % TAU;
        return (int) (a / (TAU / n)) % n;
    }

    // ---------------------------------------------------------------- отрисовка

    @Override
    public void renderBackground(DrawContext ctx, int mx, int my, float delta) {
        // без размытия ванильного фона (дорого на слабых телефонах): просто затемняем
        ctx.fill(0, 0, width, height, 0x70000000);
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        mouseX = mx;
        mouseY = my;
        renderBackground(ctx, mx, my, delta);
        EmotesModule em = ModuleManager.emotes;
        String playing = em == null ? null : em.currentId();
        int hov = hoverAt(mx, my);

        for (int[] c : cells) ctx.fill(c[0], c[1], c[2], c[3], colorOf(c[4], hov, playing));

        double mid = (rIn + rOut) / 2.0 + 1;
        float labelW = (float) (TAU * mid / n) - 6f;                          // ширина сектора на средней линии
        for (int i = 0; i < n; i++) {
            double a = -Math.PI / 2 + i * (TAU / n);
            int color = i == hov ? 0xFFFFFFFF : ids[i].equals(playing) ? 0xFFC8FFD8 : 0xFFE4E4EE;
            label(ctx, names[i], (float) (cx + Math.cos(a) * mid), (float) (cy + Math.sin(a) * mid), 0.75f, Math.max(34f, labelW), color);
        }

        String center;
        if (hov >= 0) center = names[hov];
        else if (playing != null) center = Text.translatable("kitkatvisuals.emotes.stop_short").getString();
        else center = title.getString();
        label(ctx, center, cx, cy, 0.9f, rIn * 1.6f, hov == -2 && playing != null ? 0xFFFFD0D0 : 0xFFFFFFFF);

        ctx.drawCenteredTextWithShadow(textRenderer, Text.translatable("kitkatvisuals.emotes.wheel_hint").getString(),
                width / 2, height - 12, 0xFFAAAAB8);
    }

    private int colorOf(int s, int hov, String playing) {
        if (s == -2) return playing != null ? (hov == -2 ? C_STOP_HOVER : C_STOP) : (hov == -2 ? C_DISC_HOVER : C_DISC);
        boolean isPlaying = ids[s].equals(playing);
        if (isPlaying) return hov == s ? C_PLAY_HOVER : C_PLAY;
        return hov == s ? C_HOVER : C_RING;
    }

    /** Текст по центру точки с переносом по словам; scale уменьшает шрифт, maxW в итоговых пикселях. */
    private void label(DrawContext ctx, String text, float x, float y, float scale, float maxW, int color) {
        List<String> lines = wrap(text, (int) (maxW / scale));
        var ms = ctx.getMatrices();
        ms.push();
        ms.translate(x, y, 0f);
        ms.scale(scale, scale, 1f);
        int lh = 9;
        float top = -lines.size() * lh / 2f;
        for (int i = 0; i < lines.size(); i++) {
            ctx.drawCenteredTextWithShadow(textRenderer, lines.get(i), 0, Math.round(top + i * lh), color);
        }
        ms.pop();
    }

    private List<String> wrap(String text, int maxW) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            String test = cur.length() == 0 ? word : cur + " " + word;
            if (textRenderer.getWidth(test) <= maxW || cur.length() == 0) {
                cur.setLength(0);
                cur.append(test);
            } else {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(word);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    // ---------------------------------------------------------------- ввод

    private void choose(int hov) {
        EmotesModule em = ModuleManager.emotes;
        if (em == null) {
            close();
            return;
        }
        if (hov >= 0 && hov < n) em.play(ids[hov]);
        else if (hov == -2) em.stop();
        else return;
        close();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int hov = hoverAt(mx, my);
        if (button == 0 && hov != -1) {
            choose(hov);
        } else {
            close();                                    // клик мимо круга закрывает колесо
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9) {
            int i = keyCode - GLFW.GLFW_KEY_1;
            if (i < n) {
                choose(i);
                return true;
            }
        }
        // повторное нажатие клавиши колеса закрывает его (но не автоповтор той же зажатой клавиши, которой его открыли)
        if (keyReleasedOnce && KeyBinds.EMOTES != null && KeyBinds.EMOTES.matchesKey(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (KeyBinds.EMOTES != null && KeyBinds.EMOTES.matchesKey(keyCode, scanCode)) {
            keyReleasedOnce = true;
            EmotesModule em = ModuleManager.emotes;
            // режим «зажал, навёл, отпустил»: срабатывает только после короткой паузы и только на сектор (центр не считается)
            if (em != null && em.holdSelect.value && System.currentTimeMillis() - openedAt > 350) {
                int hov = hoverAt(mouseX, mouseY);
                if (hov >= 0) {
                    choose(hov);
                    return true;
                }
            }
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
