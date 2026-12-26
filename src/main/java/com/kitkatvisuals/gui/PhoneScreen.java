package com.kitkatvisuals.gui;

import com.kitkatvisuals.link.FriendChat;
import com.kitkatvisuals.link.FriendLink;
import com.kitkatvisuals.phone.CallLink;
import com.kitkatvisuals.phone.Game2048;
import com.kitkatvisuals.phone.SnakeGame;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ConfirmLinkScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Телефон: звонки друзьям (комната Jitsi в браузере), змейка, 2048 и YouTube (поиск в браузере).
 * Всё управляется касанием или мышью; в играх работают и стрелки / WASD.
 */
public final class PhoneScreen extends Screen {
    private enum App { HOME, CALLS, SNAKE, G2048, YOUTUBE }

    private record Button(int x, int y, int w, int h, Runnable action) {}

    private static final int SNAKE_SIZE = 12;
    // игры переживают закрытие телефона
    private static final SnakeGame SNAKE = new SnakeGame(SNAKE_SIZE, new Random());
    private static final Game2048 G2048 = new Game2048(new Random());

    private App app = App.HOME;
    private final List<Button> buttons = new ArrayList<>();
    private TextFieldWidget search;
    private int ticks;
    private boolean snakeRunning;
    private int px, py, pw, ph;

    public PhoneScreen() {
        super(Text.literal("Phone"));
    }

    @Override
    protected void init() {
        pw = 150;
        ph = Math.min(230, height - 8);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        String old = search == null ? "" : search.getText();
        search = new TextFieldWidget(textRenderer, px + 10, py + 44, pw - 20, 18, Text.literal("YouTube"));
        search.setMaxLength(120);
        search.setText(old);
        if (app == App.YOUTUBE) addSelectableChild(search);
    }

    @Override
    public boolean shouldPause() { return false; }

    private void open(App next) {
        app = next;
        snakeRunning = false;
        clearAndInit();
        if (next == App.YOUTUBE) setFocused(search);
    }

    @Override
    public void tick() {
        if (app == App.SNAKE && snakeRunning && ++ticks % 4 == 0) SNAKE.step();
    }

    // ---------------------------------------------------------------- отрисовка

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        renderBackground(ctx, mx, my, delta);
        buttons.clear();
        Ui.rect(ctx, px - 3, py - 3, pw + 6, ph + 6, 14, 0xFF2A2A2A);       // корпус
        Ui.rect(ctx, px, py, pw, ph, 12, 0xFF0D0D0D);                       // экран
        Ui.rect(ctx, px + pw / 2 - 18, py + 4, 36, 5, 2, 0xFF2A2A2A);       // динамик
        if (app != App.HOME) button(ctx, mx, my, px + 6, py + 12, 16, 14, "<", () -> open(App.HOME));
        String title = switch (app) {
            case HOME -> "KitKat Phone";
            case CALLS -> "Звонки";
            case SNAKE -> "Змейка";
            case G2048 -> "2048";
            case YOUTUBE -> "YouTube";
        };
        center(ctx, title, px + pw / 2, py + 15, Ui.TEXT);
        switch (app) {
            case HOME -> home(ctx, mx, my);
            case CALLS -> calls(ctx, mx, my);
            case SNAKE -> snake(ctx, mx, my);
            case G2048 -> game2048(ctx, mx, my);
            case YOUTUBE -> youtube(ctx, mx, my, delta);
        }
    }

    private void home(DrawContext ctx, int mx, int my) {
        icon(ctx, mx, my, 0, "Звонки", 0xFF2E9E57, App.CALLS);
        icon(ctx, mx, my, 1, "Змейка", 0xFF6B8E23, App.SNAKE);
        icon(ctx, mx, my, 2, "2048", 0xFFD98E32, App.G2048);
        icon(ctx, mx, my, 3, "YouTube", 0xFFCC2222, App.YOUTUBE);
        button(ctx, mx, my, px + 18, py + 164, pw - 36, 20, "Картинки", () -> client.setScreen(new PictureScreen()));
    }

    private void icon(DrawContext ctx, int mx, int my, int i, String name, int color, App target) {
        int x = px + 18 + (i % 2) * 66;
        int y = py + 40 + (i / 2) * 62;
        Ui.rect(ctx, x, y, 48, 48, 10, color);
        center(ctx, name, x + 24, y + 20, 0xFFFFFFFF);
        buttons.add(new Button(x, y, 48, 48, () -> open(target)));
    }

    private void calls(DrawContext ctx, int mx, int my) {
        int y = py + 34;
        // входящие: свежие (до 10 минут) приглашения от друзей
        long now = System.currentTimeMillis();
        for (FriendLink.Friend f : FriendLink.friends()) {
            String link = incoming(f, now);
            if (link == null || y > py + ph - 24) continue;
            button(ctx, mx, my, px + 8, y, pw - 16, 18, "Войти: " + f.name(), () -> openLink(link));
            y += 22;
        }
        boolean any = false;
        for (FriendLink.Friend f : FriendLink.friends()) {
            if (!f.online() || y > py + ph - 24) continue;
            any = true;
            button(ctx, mx, my, px + 8, y, pw - 16, 18, "Позвонить: " + f.name(), () -> call(f));
            y += 22;
        }
        if (!any && y == py + 34) center(ctx, "Никого из друзей нет в сети", px + pw / 2, py + 50, Ui.TEXT_DIM);
    }

    private static String incoming(FriendLink.Friend f, long now) {
        List<FriendChat.Msg> history = FriendChat.history(f.id());
        for (int i = history.size() - 1; i >= 0; i--) {
            FriendChat.Msg m = history.get(i);
            if (now - m.ts() > 600_000L) break;
            if (m.mine()) continue;
            String link = CallLink.find(m.text());
            if (link != null) return link;
        }
        return null;
    }

    private void call(FriendLink.Friend f) {
        String link = CallLink.create(new SecureRandom());
        FriendChat.send(client, f, "Звонок: " + link, true);
        openLink(link);
    }

    private void openLink(String url) {
        ConfirmLinkScreen.open(this, url);       // ванильное окно: открыть в браузере или скопировать
    }

    private void youtube(DrawContext ctx, int mx, int my, float delta) {
        search.render(ctx, mx, my, delta);
        button(ctx, mx, my, px + 10, py + 68, pw - 20, 18, "Искать", this::searchYoutube);
        button(ctx, mx, my, px + 10, py + 90, pw - 20, 18, "Главная YouTube", () -> openLink("https://www.youtube.com/"));
        center(ctx, "Откроется в браузере", px + pw / 2, py + 118, Ui.TEXT_DIM);
    }

    private void searchYoutube() {
        String q = search.getText().trim();
        if (!q.isEmpty()) openLink("https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, StandardCharsets.UTF_8));
    }

    private void snake(DrawContext ctx, int mx, int my) {
        int cell = Math.max(4, Math.min((pw - 16) / SNAKE_SIZE, (ph - 64) / SNAKE_SIZE));
        int bx = px + (pw - cell * SNAKE_SIZE) / 2;
        int by = py + 34;
        ctx.fill(bx, by, bx + cell * SNAKE_SIZE, by + cell * SNAKE_SIZE, 0xFF1C1C1C);
        for (int c : SNAKE.body()) square(ctx, bx, by, cell, c % SNAKE_SIZE, c / SNAKE_SIZE, 0xFF55DD55);
        if (SNAKE.food() >= 0) square(ctx, bx, by, cell, SNAKE.food() % SNAKE_SIZE, SNAKE.food() / SNAKE_SIZE, 0xFFFF5555);
        String status = SNAKE.over() ? "Конец: " + SNAKE.score() : "Счёт: " + SNAKE.score();
        center(ctx, status, px + pw / 2, by + cell * SNAKE_SIZE + 4, Ui.TEXT);
        String label = SNAKE.over() ? "Заново" : snakeRunning ? "Пауза" : "Старт";
        button(ctx, mx, my, px + 40, py + ph - 20, pw - 80, 14, label, () -> {
            if (SNAKE.over()) {
                SNAKE.reset();
                snakeRunning = true;
            } else {
                snakeRunning = !snakeRunning;
            }
        });
        pad(ctx, mx, my);
    }

    private void game2048(DrawContext ctx, int mx, int my) {
        int cell = Math.max(16, Math.min((pw - 16) / 4, (ph - 64) / 4));
        int bx = px + (pw - cell * 4) / 2;
        int by = py + 34;
        for (int i = 0; i < 16; i++) {
            int x = bx + (i % 4) * cell;
            int y = by + (i / 4) * cell;
            int v = G2048.cell(i);
            int color = v == 0 ? 0xFF1C1C1C : 0xFF000000 | (0x6B4A2A + Integer.numberOfTrailingZeros(v) * 0x0D0802);
            Ui.rect(ctx, x + 1, y + 1, cell - 2, cell - 2, 4, color);
            if (v != 0) center(ctx, Integer.toString(v), x + cell / 2, y + cell / 2 - 4, 0xFFFFFFFF);
        }
        String status = (G2048.over() ? "Конец: " : "Счёт: ") + G2048.score();
        center(ctx, status, px + pw / 2, by + cell * 4 + 4, Ui.TEXT);
        button(ctx, mx, my, px + 40, py + ph - 20, pw - 80, 14, "Заново", G2048::reset);
        pad(ctx, mx, my);
    }

    /** Крестовина справа от телефона (или слева, если справа нет места). */
    private void pad(DrawContext ctx, int mx, int my) {
        int s = 26;
        int x = px + pw + 10;
        if (x + s * 3 > width) x = Math.max(0, px - 10 - s * 3);
        int y = py + ph - s * 3 - 8;
        button(ctx, mx, my, x + s, y, s, s, "^", () -> direction(0, -1));
        button(ctx, mx, my, x, y + s, s, s, "<", () -> direction(-1, 0));
        button(ctx, mx, my, x + s * 2, y + s, s, s, ">", () -> direction(1, 0));
        button(ctx, mx, my, x + s, y + s * 2, s, s, "v", () -> direction(0, 1));
    }

    private void direction(int dx, int dy) {
        if (app == App.SNAKE) {
            SNAKE.turn(dx, dy);
            if (!SNAKE.over()) snakeRunning = true;
        } else if (app == App.G2048) {
            G2048.move(dx, dy);
        }
    }

    private static void square(DrawContext ctx, int bx, int by, int cell, int x, int y, int color) {
        ctx.fill(bx + x * cell + 1, by + y * cell + 1, bx + (x + 1) * cell - 1, by + (y + 1) * cell - 1, color);
    }

    private void button(DrawContext ctx, int mx, int my, int x, int y, int w, int h, String label, Runnable action) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        Ui.rect(ctx, x, y, w, h, 4, hover ? Ui.FIELD_HOVER : Ui.FIELD);
        center(ctx, label, x + w / 2, y + (h - 8) / 2, Ui.TEXT);
        buttons.add(new Button(x, y, w, h, action));
    }

    private static void center(DrawContext ctx, String s, int cx, int y, int color) {
        Hud.text(ctx, s, cx - Hud.w(s) / 2, y, color);
    }

    // ---------------------------------------------------------------- ввод

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            for (Button b : buttons) {
                if (mx >= b.x() && mx < b.x() + b.w() && my >= b.y() && my < b.y() + b.h()) {
                    b.action().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (app == App.YOUTUBE && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            searchYoutube();
            return true;
        }
        if (app == App.SNAKE || app == App.G2048) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W -> { direction(0, -1); return true; }
                case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S -> { direction(0, 1); return true; }
                case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A -> { direction(-1, 0); return true; }
                case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D -> { direction(1, 0); return true; }
                default -> { }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
